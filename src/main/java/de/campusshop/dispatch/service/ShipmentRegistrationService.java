package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ManifestKeys;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

import de.campusshop.dispatch.model.RatedParcel;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import de.campusshop.dispatch.model.Tariff;

import java.time.Instant;
import java.util.List;


/**
 * Registers a validated manifest. Dependencies are wired for you through constructor injection.
 * implement {@link #register} in the order of CW2 spec §4.0 — duplicate check,
 * archive in S3, price every parcel, index in DynamoDB, and remove the archived object again if the
 * DynamoDB write fails.
 */
@Service
public class ShipmentRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentRegistrationService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final TariffClient tariffClient;
    private final ChargeCalculator calculator;
    private final ManifestMapper mapper;
    private final Clock clock;

    /** Lock stripes: registrations of the same manifestNo run one at a time (D2, M3). */
    private static final int LOCK_STRIPES = 64;
    private final Object[] manifestLocks =
            java.util.stream.Stream.generate(Object::new).limit(LOCK_STRIPES).toArray();

    public ShipmentRegistrationService(ShipmentRepository shipments, ManifestArchive archive, TariffClient tariffClient,
                                       ChargeCalculator calculator, ManifestMapper mapper, Clock clock) {
        this.shipments = shipments;
        this.archive = archive;
        this.tariffClient = tariffClient;
        this.calculator = calculator;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * @param manifest    the parsed and validated manifest
     * @param rawManifest the request body exactly as received; this is what goes to S3
     */
    public ShipmentRecord register(DispatchManifest manifest, byte[] rawManifest) {
        // The duplicate check and the DynamoDB write must not interleave for the same manifestNo,
        // otherwise concurrent requests all pass the check (D2). This holds within one instance;
        // across instances a conditional DynamoDB write would be needed (see LO4).
        Object lock = manifestLocks[Math.floorMod(manifest.manifestNo().hashCode(), LOCK_STRIPES)];
        synchronized (lock) {
            return registerLocked(manifest, rawManifest);
        }
    }

    private ShipmentRecord registerLocked(DispatchManifest manifest, byte[] rawManifest) {
        String manifestNo = manifest.manifestNo();
        String carrierId = manifest.carrier().carrierId();

        if (shipments.manifestExists(manifestNo)) {
            log.info("Duplicate manifest {} rejected", manifestNo);
            throw new DuplicateManifestException(manifestNo);
        }

        String shipmentRef = UUID.randomUUID().toString();
        String manifestKey = ManifestKeys.keyFor(carrierId, shipmentRef);

        archive.archive(manifestKey, rawManifest);

        // Everything after the archive is covered: if pricing or the DynamoDB write fails,
        // the archived manifest is removed so S3 and DynamoDB never disagree (R8).
        try {
            List<RatedParcel> ratedParcels = new ArrayList<>();
            BigDecimal totalCharge = BigDecimal.ZERO;

            for (int i = 0; i < manifest.parcels().size(); i++) {
                ParcelDto parcel = manifest.parcels().get(i);
                int parcelNo = i + 1;

                Optional<Tariff> tariff = tariffClient.findTariff(parcel.tariffCode());

                if (tariff.isPresent()) {
                    BigDecimal charge = calculator.charge(tariff.get(), parcel.weightKg());
                    ratedParcels.add(new RatedParcel(parcelNo, parcel.tariffCode(), parcel.weightKg(), tariff.get(), charge));
                    totalCharge = totalCharge.add(charge);   // only RATED parcels count
                } else {
                    log.warn("Parcel {} ({}) of shipment {} is UNRATED", parcelNo, parcel.tariffCode(), shipmentRef);
                    ratedParcels.add(new RatedParcel(parcelNo, parcel.tariffCode(), parcel.weightKg(), null, null));
                }
            }

            ShipmentItem item = new ShipmentItem(
                    shipmentRef,
                    manifestNo,
                    carrierId,
                    manifest.dispatchDate(),
                    Instant.now(clock),
                    ShipmentState.REGISTERED,
                    ratedParcels.size(),
                    totalCharge,
                    manifestKey);

            shipments.put(item);

            log.info("Registered shipment {} for manifest {} ({} parcels, total {})",
                    shipmentRef, manifestNo, item.parcelCount(), totalCharge);

            return mapper.toRecord(item, ratedParcels);

        } catch (RuntimeException e) {
            log.error("Registration of shipment {} failed; removing archived manifest {}", shipmentRef, manifestKey, e);
            archive.remove(manifestKey);
            throw e;
        }
    }
}
