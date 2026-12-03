package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import java.util.List;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class DynamoShipmentRepositoryTest {

    @Mock
    private DynamoDbClient dynamo;

    private DynamoShipmentRepository repository;

    private final ShipmentItem item = new ShipmentItem(
            "1f2e3d4c-5b6a-4789-8abc-def012345678",
            "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
            "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b",
            LocalDate.parse("2026-11-20"),
            Instant.parse("2026-11-20T09:15:00Z"),
            ShipmentState.REGISTERED,
            2,
            new BigDecimal("16.99"),
            "manifests/9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b/1f2e3d4c-5b6a-4789-8abc-def012345678.json");

    @BeforeEach
    void setUp() {
        repository = new DynamoShipmentRepository(dynamo,
                new DispatchProperties(null, new DispatchProperties.Shipments("campusshop-shipments"), null));
    }

    @Test
    void putWritesTheItemWithNumericCounts() {
        repository.put(item);

        ArgumentCaptor<PutItemRequest> captor = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(dynamo).putItem(captor.capture());
        Map<String, AttributeValue> stored = captor.getValue().item();

        assertEquals("campusshop-shipments", captor.getValue().tableName());
        assertEquals(9, stored.size());
        assertEquals(item.manifestNo(), stored.get("manifestNo").s());
        assertEquals("2", stored.get("parcelCount").n());
        assertEquals("16.99", stored.get("totalCharge").n());
    }

    @Test
    void getReturnsEmptyWhenThereIsNoItem() {
        when(dynamo.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().build());

        assertTrue(repository.get(item.shipmentRef()).isEmpty());
    }

    @Test
    void getReadsTheItemBack() {
        Map<String, AttributeValue> stored = Map.of(
                "shipmentRef", AttributeValue.fromS(item.shipmentRef()),
                "manifestNo", AttributeValue.fromS(item.manifestNo()),
                "carrierId", AttributeValue.fromS(item.carrierId()),
                "dispatchDate", AttributeValue.fromS("2026-11-20"),
                "registeredAt", AttributeValue.fromS("2026-11-20T09:15:00Z"),
                "state", AttributeValue.fromS("REGISTERED"),
                "parcelCount", AttributeValue.fromN("2"),
                "totalCharge", AttributeValue.fromN("16.99"),
                "manifestKey", AttributeValue.fromS(item.manifestKey()));
        when(dynamo.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(stored).build());

        assertEquals(Optional.of(item), repository.get(item.shipmentRef()));
    }

    @Test
    void manifestExistsQueriesTheManifestIndex() {
        when(dynamo.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().count(1).build());

        assertTrue(repository.manifestExists(item.manifestNo()));

        ArgumentCaptor<QueryRequest> captor = ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo).query(captor.capture());    assertEquals("manifest-index", captor.getValue().indexName());
        assertEquals(item.manifestNo(), captor.getValue().expressionAttributeValues().get(":m").s());
    }

    @Test
    void removeDeletesByShipmentRef() {
        repository.remove(item.shipmentRef());

        ArgumentCaptor<DeleteItemRequest> captor = ArgumentCaptor.forClass(DeleteItemRequest.class);
        verify(dynamo).deleteItem(captor.capture());
        assertEquals(item.shipmentRef(), captor.getValue().key().get("shipmentRef").s());
    }

    // T9 (C3, R9): listByCarrier queries the carrier-dispatch-index, ascending, and never scans
    @Test
    void listByCarrierQueriesTheCarrierIndexAscendingAndNeverScans() {
        Map<String, AttributeValue> stored = Map.of(
                "shipmentRef", AttributeValue.fromS(item.shipmentRef()),
                "manifestNo", AttributeValue.fromS(item.manifestNo()),
                "carrierId", AttributeValue.fromS(item.carrierId()),
                "dispatchDate", AttributeValue.fromS("2026-11-20"),
                "registeredAt", AttributeValue.fromS("2026-11-20T09:15:00Z"),
                "state", AttributeValue.fromS("REGISTERED"),
                "parcelCount", AttributeValue.fromN("2"),
                "totalCharge", AttributeValue.fromN("16.99"),
                "manifestKey", AttributeValue.fromS(item.manifestKey()));
        // queryPaginator is a default method on the client: let it run for real, so it calls query()
        when(dynamo.queryPaginator(any(QueryRequest.class))).thenCallRealMethod();
        when(dynamo.query(any(QueryRequest.class)))
                .thenReturn(QueryResponse.builder().items(stored).count(1).build());

        List<ShipmentItem> result = repository.listByCarrier(item.carrierId());

        assertEquals(List.of(item), result);
        ArgumentCaptor<QueryRequest> captor = ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo).query(captor.capture());
        assertEquals("carrier-dispatch-index", captor.getValue().indexName());
        assertEquals(item.carrierId(), captor.getValue().expressionAttributeValues().get(":c").s());
        assertTrue(captor.getValue().scanIndexForward());          // ascending = oldest dispatchDate first
        verify(dynamo, never()).scan(any(ScanRequest.class));     // C3: never a Scan
    }
}