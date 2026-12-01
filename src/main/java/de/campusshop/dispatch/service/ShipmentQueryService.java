package de.campusshop.dispatch.service;

import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.exception.ShipmentNotFoundException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read and delete operations on registered shipments. Unknown shipments end in
 * {@code ShipmentNotFoundException} (404).
 * implement the four methods and document your deletion policy here — see
 * CW2 spec §2.1.
 */
@Service
public class ShipmentQueryService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentQueryService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final ManifestMapper mapper;

    public ShipmentQueryService(ShipmentRepository shipments, ManifestArchive archive, ManifestMapper mapper) {
        this.shipments = shipments;
        this.archive = archive;
        this.mapper = mapper;
    }

    public ShipmentSummary find(String shipmentRef) {
        Optional<ShipmentItem> result = shipments.get(shipmentRef);

        if (result.isEmpty()) {
            throw new ShipmentNotFoundException(shipmentRef);
        }

        ShipmentItem item = result.get();
        return mapper.toSummary(item);
    }

    /** Oldest dispatchDate first. */
    public List<ShipmentSummary> listByCarrier(String carrierId) {
        List<ShipmentItem> items = shipments.listByCarrier(carrierId);

        List<ShipmentSummary> summaries = new ArrayList<>();
        for (ShipmentItem item : items) {
            ShipmentSummary summary = mapper.toSummary(item);
            summaries.add(summary);
        }

        return summaries;

    }

    /** The archived manifest bytes. */
    public byte[] manifest(String shipmentRef) {
        Optional<ShipmentItem> result = shipments.get(shipmentRef);

        if (result.isEmpty()) {
            throw new ShipmentNotFoundException(shipmentRef);
        }

        ShipmentItem item = result.get();
        Optional<byte[]> bytes = archive.fetch(item.manifestKey());

        if (bytes.isEmpty()) {
            throw new ShipmentNotFoundException(shipmentRef);
        }

        return bytes.get();
    }

    public void delete(String shipmentRef) {
        Optional<ShipmentItem> result = shipments.get(shipmentRef);

        if (result.isEmpty()) {
            throw new ShipmentNotFoundException(shipmentRef);
        }

        ShipmentItem item = result.get();

        shipments.remove(shipmentRef);
        archive.remove(item.manifestKey());

        log.info("Deleted shipment {} and its archived manifest {}", shipmentRef, item.manifestKey());
    }
}
