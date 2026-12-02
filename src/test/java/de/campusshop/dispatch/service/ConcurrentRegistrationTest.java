package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.SimulationTariffClient;
import de.campusshop.dispatch.dto.CarrierDto;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.repository.InMemoryManifestArchive;
import de.campusshop.dispatch.repository.InMemoryShipmentRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T2 (M3, R2): concurrent POSTs of the same manifestNo must register it exactly once.
 * Integration level: real service, in-memory S3/DynamoDB, simulated tariffs.
 */
class ConcurrentRegistrationTest {

    private static final String CARRIER_ID = "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b";
    private static final int REPETITIONS = 20;

    @ParameterizedTest(name = "{0} concurrent requests with the same manifestNo")
    @ValueSource(ints = {2, 5, 10})
    void concurrentDuplicatesAreRegisteredOnlyOnce(int threads) throws Exception {
        int repetitionsWithDuplicates = 0;

        for (int r = 0; r < REPETITIONS; r++) {
            InMemoryShipmentRepository shipments = new InMemoryShipmentRepository();
            ShipmentRegistrationService service = new ShipmentRegistrationService(
                    shipments, new InMemoryManifestArchive(), new SimulationTariffClient(),
                    new ChargeCalculator(), new ManifestMapper(), Clock.systemUTC());
            DispatchManifest manifest = manifest(UUID.randomUUID().toString());

            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(() -> {
                    start.await();                 // all threads wait, then go together
                    try {
                        service.register(manifest, "{}".getBytes());
                        return true;               // registered
                    } catch (DuplicateManifestException e) {
                        return false;              // rejected with 409
                    }
                }));
            }
            start.countDown();

            int registered = 0;
            for (Future<Boolean> f : results) {
                if (f.get()) registered++;
            }
            pool.shutdown();

            if (registered != 1 || shipments.listByCarrier(CARRIER_ID).size() != 1) {
                repetitionsWithDuplicates++;
            }
        }

        System.out.printf("M3: %d threads -> %d of %d repetitions registered the manifest more than once%n",
                threads, repetitionsWithDuplicates, REPETITIONS);
        assertThat(repetitionsWithDuplicates).isZero();
    }

    private static DispatchManifest manifest(String manifestNo) {
        return new DispatchManifest(manifestNo,
                new CarrierDto(CARRIER_ID, "Campus Couriers", "ops@campus-couriers.example"),
                LocalDate.parse("2026-11-20"), "EDI-01",
                List.of(new ParcelDto("TRF-1", new BigDecimal("2.5"))));
    }
}