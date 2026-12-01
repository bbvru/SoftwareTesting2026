package de.campusshop.dispatch.mapper;

import de.campusshop.dispatch.dto.ParcelCharge;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.dto.TariffResponse;
import de.campusshop.dispatch.model.RatedParcel;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import de.campusshop.dispatch.model.Tariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ManifestMapperTest {
    private final ManifestMapper mapper = new ManifestMapper();

    private final Tariff trf1 = new Tariff("TRF-1", "Standard",
            new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"));

    private final ShipmentItem item = new ShipmentItem(
            "1f2e3d4c-5b6a-4789-8abc-def012345678",
            "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
            "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b",
            LocalDate.parse("2026-11-20"),
            Instant.parse("2026-11-20T09:15:00Z"),
            ShipmentState.REGISTERED,
            2,
            new BigDecimal("8.25"),
            "manifests/9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b/1f2e3d4c-5b6a-4789-8abc-def012345678.json");

    @Test
    void toTariffCopiesAllPricingFields() {
        TariffResponse response = new TariffResponse("TRF-1", "Standard",
                new BigDecimal("4.50"), new BigDecimal("1.20"), new BigDecimal("0.10"), 2);

        Tariff tariff = mapper.toTariff(response);

        assertEquals("TRF-1", tariff.code());
        assertEquals("Standard", tariff.serviceName());
        assertEquals(new BigDecimal("4.50"), tariff.baseFee());
        assertEquals(new BigDecimal("1.20"), tariff.pricePerKg());
        assertEquals(new BigDecimal("0.10"), tariff.fuelSurchargeRate());
    }

    @Test
    void toParcelChargeForRatedParcelFillsTariffFields() {
        RatedParcel parcel = new RatedParcel(1, "TRF-1", new BigDecimal("2.5"), trf1, new BigDecimal("8.25"));

        ParcelCharge charge = mapper.toParcelCharge(parcel);

        assertEquals(1, charge.parcelNo());
        assertEquals("TRF-1", charge.tariffCode());
        assertEquals("Standard", charge.serviceName());
        assertEquals(new BigDecimal("2.5"), charge.weightKg());
        assertEquals(new BigDecimal("4.50"), charge.baseFee());
        assertEquals(new BigDecimal("1.20"), charge.pricePerKg());
        assertEquals(new BigDecimal("0.10"), charge.fuelSurchargeRate());
        assertEquals(new BigDecimal("8.25"), charge.charge());
        assertEquals(Rating.RATED, charge.rating());
    }

    @Test
    void toParcelChargeForUnratedParcelLeavesTariffFieldsNull() {
        RatedParcel parcel = new RatedParcel(2, "TRF-350", new BigDecimal("1.0"), null, null);

        ParcelCharge charge = mapper.toParcelCharge(parcel);

        // kept position, code, and weight
        assertEquals(2, charge.parcelNo());
        assertEquals("TRF-350", charge.tariffCode());
        assertEquals(new BigDecimal("1.0"), charge.weightKg());
        // null everything from the tariff, and the charge
        assertNull(charge.serviceName());
        assertNull(charge.baseFee());
        assertNull(charge.pricePerKg());
        assertNull(charge.fuelSurchargeRate());
        assertNull(charge.charge());
        assertEquals(Rating.UNRATED, charge.rating());
    }

    @Test
    void toRecordCopiesItemAndKeepsParcelOrder() {
        List<RatedParcel> parcels = List.of(
                new RatedParcel(1, "TRF-1", new BigDecimal("2.5"), trf1, new BigDecimal("8.25")),
                new RatedParcel(2, "TRF-350", new BigDecimal("1.0"), null, null));

        ShipmentRecord record = mapper.toRecord(item, parcels);

        assertEquals(item.shipmentRef(), record.shipmentRef());
        assertEquals(item.manifestNo(), record.manifestNo());
        assertEquals(item.carrierId(), record.carrierId());
        assertEquals(item.dispatchDate(), record.dispatchDate());
        assertEquals(item.registeredAt(), record.registeredAt());
        assertEquals(ShipmentState.REGISTERED, record.state());
        assertEquals(2, record.parcelCount());
        assertEquals(new BigDecimal("8.25"), record.totalCharge());
        assertEquals(item.manifestKey(), record.manifestKey());

        assertEquals(2, record.parcels().size());
        assertEquals(1, record.parcels().get(0).parcelNo());
        assertEquals(Rating.RATED, record.parcels().get(0).rating());
        assertEquals(2, record.parcels().get(1).parcelNo());
        assertEquals(Rating.UNRATED, record.parcels().get(1).rating());
    }

    @Test
    void toSummaryCopiesAllStoredFields() {
        ShipmentSummary summary = mapper.toSummary(item);

        assertEquals(item.shipmentRef(), summary.shipmentRef());
        assertEquals(item.manifestNo(), summary.manifestNo());
        assertEquals(item.carrierId(), summary.carrierId());
        assertEquals(item.dispatchDate(), summary.dispatchDate());
        assertEquals(item.registeredAt(), summary.registeredAt());
        assertEquals(item.state(), summary.state());
        assertEquals(item.parcelCount(), summary.parcelCount());
        assertEquals(item.totalCharge(), summary.totalCharge());
        assertEquals(item.manifestKey(), summary.manifestKey());
    }
}