package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import java.util.Map;

/**
 * DynamoDB implementation of {@link ShipmentRepository}. The table and both GSIs are pre-created by
 * the environment; never create them here. Use {@code GetItem} and {@code Query} only — no
 * {@code Scan}.
 *
 * <ul>
 *   <li>partition key {@code shipmentRef};</li>
 *   <li>{@code manifest-index}: partition key {@code manifestNo} (duplicate check);</li>
 *   <li>{@code carrier-dispatch-index}: partition key {@code carrierId}, sort key {@code dispatchDate}.</li>
 * </ul>
 * implement the five methods — see CW2 spec §4.2 and Appendix D.
 */
@Repository
@Profile("!inmemory")
public class DynamoShipmentRepository implements ShipmentRepository {

    static final String MANIFEST_INDEX = "manifest-index";
    static final String CARRIER_DISPATCH_INDEX = "carrier-dispatch-index";

    private final DynamoDbClient dynamo;
    private final String table;

    public DynamoShipmentRepository(DynamoDbClient dynamo, DispatchProperties properties) {
        this.dynamo = dynamo;
        this.table = properties.shipments().table();
    }

    @Override
    public void put(ShipmentItem item) {

        Map<String, AttributeValue> attributes = new HashMap<>();

        attributes.put("shipmentRef", AttributeValue.fromS(item.shipmentRef()));
        attributes.put("manifestNo", AttributeValue.fromS(item.manifestNo()));
        attributes.put("carrierId", AttributeValue.fromS(item.carrierId()));
        attributes.put("dispatchDate", AttributeValue.fromS(item.dispatchDate().toString()));
        attributes.put("registeredAt", AttributeValue.fromS(item.registeredAt().toString()));
        attributes.put("state", AttributeValue.fromS(item.state().toString()));
        attributes.put("parcelCount", AttributeValue.fromN(String.valueOf(item.parcelCount())));
        attributes.put("totalCharge", AttributeValue.fromN(item.totalCharge().toPlainString()));
        attributes.put("manifestKey", AttributeValue.fromS(item.manifestKey()));

        PutItemRequest request = PutItemRequest.builder()
                .tableName(table)
                .item(attributes)
                .build();

        dynamo.putItem(request);
    }

    @Override
    public Optional<ShipmentItem> get(String shipmentRef) {

        GetItemRequest request = GetItemRequest.builder()
                .tableName(table)
                .key(Map.of("shipmentRef", AttributeValue.fromS(shipmentRef)))
                .build();

        GetItemResponse response = dynamo.getItem(request);

        if (!response.hasItem() || response.item().isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(toShipment(response.item()));
    }

    private ShipmentItem toShipment(Map<String, AttributeValue> item) {
        return new ShipmentItem(
                item.get("shipmentRef").s(),
                item.get("manifestNo").s(),
                item.get("carrierId").s(),
                LocalDate.parse(item.get("dispatchDate").s()),
                Instant.parse(item.get("registeredAt").s()),
                ShipmentState.valueOf(item.get("state").s()),
                Integer.parseInt(item.get("parcelCount").n()),
                new BigDecimal(item.get("totalCharge").n()),
                item.get("manifestKey").s());
    }

    @Override
    public boolean manifestExists(String manifestNo) {

        QueryRequest request = QueryRequest.builder()
                .tableName(table)
                .indexName(MANIFEST_INDEX)
                .keyConditionExpression("manifestNo = :m")
                .expressionAttributeValues(Map.of(":m", AttributeValue.fromS(manifestNo)))
                .limit(1)
                .build();

        QueryResponse response = dynamo.query(request);

        if (response.count() > 0) {
            return true;
        }
        return false;

    }

    @Override
    public List<ShipmentItem> listByCarrier(String carrierId) {

        QueryRequest request = QueryRequest.builder()
                .tableName(table)
                .indexName(CARRIER_DISPATCH_INDEX)
                .keyConditionExpression("carrierId = :c")
                .expressionAttributeValues(Map.of(":c", AttributeValue.fromS(carrierId)))
                .scanIndexForward(true)
                .build();

        return dynamo.queryPaginator(request)
                .items()
                .stream()
                .map(this::toShipment)
                .toList();

    }

    @Override
    public void remove(String shipmentRef) {

        DeleteItemRequest request = DeleteItemRequest.builder()
                .tableName(table)
                .key(Map.of("shipmentRef", AttributeValue.fromS(shipmentRef)))
                .build();

        dynamo.deleteItem(request);
    }
}
