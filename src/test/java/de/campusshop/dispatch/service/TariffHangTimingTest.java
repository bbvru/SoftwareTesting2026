package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.RestTariffClient;
import de.campusshop.dispatch.dto.CarrierDto;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.repository.InMemoryManifestArchive;
import de.campusshop.dispatch.repository.InMemoryShipmentRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T5 (M2): when the tariff service never answers, registration still completes,
 * taking at most the configured timeout (2000 ms) per parcel.
 */
class TariffHangTimingTest {

    private static final int TIMEOUT_MS = 2000;   // same as tariff-service.timeout-ms in application.yml
    private static ServerSocket hangingServer;
    private static final List<Socket> held = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void startServerThatNeverAnswers() throws IOException {
        hangingServer = new ServerSocket(0);   // any free port
        Thread acceptor = new Thread(() -> {
            while (!hangingServer.isClosed()) {
                try {
                    held.add(hangingServer.accept());   // accept, then never reply
                } catch (IOException e) {
                    return;
                }
            }
        });
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterAll
    static void stopServer() throws IOException {
        for (Socket s : held) s.close();
        hangingServer.close();
    }

    @ParameterizedTest(name = "{0} parcel(s) with a tariff service that never replies")
    @ValueSource(ints = {1, 2, 5})
    void registrationCompletesWithinTimeoutPerParcel(int parcels) {
        // Same timeouts as TariffClientConfig
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(TIMEOUT_MS));
        factory.setReadTimeout(Duration.ofMillis(TIMEOUT_MS));
        RestClient restClient = RestClient.builder()
                .baseUrl("http://localhost:" + hangingServer.getLocalPort())
                .requestFactory(factory)
                .build();

        ShipmentRegistrationService service = new ShipmentRegistrationService(
                new InMemoryShipmentRepository(), new InMemoryManifestArchive(),
                new RestTariffClient(restClient, new ManifestMapper()),
                new ChargeCalculator(), new ManifestMapper(), Clock.systemUTC());

        long start = System.nanoTime();
        ShipmentRecord record = service.register(manifest(parcels), "{}".getBytes());
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        System.out.printf("M2: %d parcel(s) -> %d ms (limit %d ms)%n", parcels, elapsedMs, parcels * TIMEOUT_MS);

        assertThat(record.parcels()).allMatch(p -> p.rating() == Rating.UNRATED);   // completed, all unrated
        assertThat(elapsedMs).isLessThanOrEqualTo(parcels * TIMEOUT_MS + 1000L);     // 1 s margin for overhead
    }

    private static DispatchManifest manifest(int parcels) {
        List<ParcelDto> list = IntStream.range(0, parcels)
                .mapToObj(i -> new ParcelDto("TRF-" + (i + 1), new BigDecimal("1.0")))
                .toList();
        return new DispatchManifest(UUID.randomUUID().toString(),
                new CarrierDto("9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b", "Campus Couriers", "ops@campus-couriers.example"),
                LocalDate.parse("2026-11-20"), "EDI-01", list);
    }
}