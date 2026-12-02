package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.CarrierDto;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.Tariff;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ShipmentRegistrationService} with <b>mocked</b> repository, archive and
 * tariff client. Cover the success path, the UNRATED path, the duplicate path and the clean-up when
 * the DynamoDB write fails. The mocks are wired for you below.
 */
@ExtendWith(MockitoExtension.class)
class ShipmentRegistrationServiceTest {

    private static final String MANIFEST_NO = "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8";
    private static final String CARRIER_ID = "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b";

    private static final Tariff TRF_1 = new Tariff("TRF-1", "Standard",
            new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"));
    private static final Tariff TRF_2 = new Tariff("TRF-2", "Express",
            new BigDecimal("6.00"), new BigDecimal("2.00"), new BigDecimal("0.15"));

    @Mock
    private ShipmentRepository shipments;
    @Mock
    private ManifestArchive archive;
    @Mock
    private TariffClient tariffClient;

    private ShipmentRegistrationService service;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T09:15:00Z"), ZoneOffset.UTC);

    /** The raw body, with an unknown field: it must reach S3 untouched. */
    private final byte[] rawManifest = "{\"carrierInternalNotes\":\"keep me\"}".getBytes();

    @BeforeEach
    void setUp() {
        service = new ShipmentRegistrationService(shipments, archive, tariffClient, new ChargeCalculator(),
                new ManifestMapper(), clock);
    }

    @Test
    void registersArchivesAndIndexesAShipment() {
        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(TRF_1));
        when(tariffClient.findTariff("TRF-2")).thenReturn(Optional.of(TRF_2));

        ShipmentRecord record = service.register(manifest("TRF-1", "TRF-2"), rawManifest);

        assertThat(record.parcels().get(0).rating()).isEqualTo(Rating.RATED);
        assertThat(record.parcels().get(0).charge()).isEqualByComparingTo("8.25");
        assertThat(record.parcels().get(1).rating()).isEqualTo(Rating.RATED);
        assertThat(record.parcels().get(1).charge()).isEqualByComparingTo("8.74");
        assertThat(record.totalCharge()).isEqualByComparingTo("16.99");
        assertThat(record.manifestKey()).isEqualTo("manifests/" + CARRIER_ID + "/" + record.shipmentRef() + ".json");

        // the raw bytes go to S3 under that key
        verify(archive).archive(record.manifestKey(), rawManifest);

        // the item that goes to DynamoDB
        ArgumentCaptor<ShipmentItem> saved = ArgumentCaptor.forClass(ShipmentItem.class);
        verify(shipments).put(saved.capture());
        assertThat(saved.getValue().shipmentRef()).isEqualTo(record.shipmentRef());
        assertThat(saved.getValue().manifestNo()).isEqualTo(MANIFEST_NO);
        assertThat(saved.getValue().carrierId()).isEqualTo(CARRIER_ID);
        assertThat(saved.getValue().dispatchDate()).isEqualTo(LocalDate.parse("2026-11-20"));
        assertThat(saved.getValue().registeredAt()).isEqualTo(clock.instant());
        assertThat(saved.getValue().parcelCount()).isEqualTo(2);
        assertThat(saved.getValue().totalCharge()).isEqualByComparingTo("16.99");
    }

    @Test
    void unknownTariffLeavesTheParcelUnrated() {
        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(TRF_1));
        when(tariffClient.findTariff("TRF-350")).thenReturn(Optional.empty());

        ShipmentRecord record = service.register(manifest("TRF-1", "TRF-350"), rawManifest);

        assertThat(record.parcels().get(0).rating()).isEqualTo(Rating.RATED);
        assertThat(record.parcels().get(1).rating()).isEqualTo(Rating.UNRATED);
        assertThat(record.parcels().get(1).charge()).isNull();
        assertThat(record.parcels().get(1).baseFee()).isNull();
        assertThat(record.parcelCount()).isEqualTo(2);                // still counted
        assertThat(record.totalCharge()).isEqualByComparingTo("8.25"); // left out of the total

        ArgumentCaptor<ShipmentItem> saved = ArgumentCaptor.forClass(ShipmentItem.class);
        verify(shipments).put(saved.capture());
        assertThat(saved.getValue().totalCharge()).isEqualByComparingTo("8.25");
    }

    @Test
    void duplicateManifestIsRejectedBeforeAnythingIsWritten() {
        when(shipments.manifestExists(MANIFEST_NO)).thenReturn(true);

        assertThatThrownBy(() -> service.register(manifest("TRF-1", "TRF-2"), rawManifest))
                .isInstanceOf(DuplicateManifestException.class);

        verifyNoInteractions(archive, tariffClient); // nothing archived, nothing priced
        verify(shipments, never()).put(any());       // nothing indexed
    }

    @Test
    void failedIndexWriteRemovesTheArchivedManifest() {
        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(TRF_1));
        when(tariffClient.findTariff("TRF-2")).thenReturn(Optional.of(TRF_2));
        doThrow(new IllegalStateException("DynamoDB down")).when(shipments).put(any());

        assertThatThrownBy(() -> service.register(manifest("TRF-1", "TRF-2"), rawManifest))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("DynamoDB down"); // the original failure is rethrown (500)

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(archive).archive(key.capture(), eq(rawManifest));
        verify(archive).remove(key.getValue()); // the same object is removed again
    }

    // T1 (R8): a failure while pricing, after archiving, must also remove the archived manifest
    @Test
    void failureWhilePricingRemovesTheArchivedManifest() {
        Tariff broken = new Tariff("TRF-1", "Standard", null, new BigDecimal("1.20"), new BigDecimal("0.10"));
        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(broken)); // baseFee missing

        assertThatThrownBy(() -> service.register(manifest("TRF-1", "TRF-2"), rawManifest))
                .isInstanceOf(NullPointerException.class);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(archive).archive(key.capture(), eq(rawManifest));
        verify(archive).remove(key.getValue());   // fails today: nothing removes it
        verify(shipments, never()).put(any());
    }

    /** A manifest with two parcels: the first weighs 2.5 kg, the second 0.8 kg. */
    private static DispatchManifest manifest(String firstCode, String secondCode) {
        return new DispatchManifest(MANIFEST_NO,
                new CarrierDto(CARRIER_ID, "Campus Couriers", "ops@campus-couriers.example"),
                LocalDate.parse("2026-11-20"), "EDI-01",
                List.of(new ParcelDto(firstCode, new BigDecimal("2.5")),
                        new ParcelDto(secondCode, new BigDecimal("0.8"))));
    }
}