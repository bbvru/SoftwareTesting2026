package de.campusshop.dispatch.client;

import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Tariff;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(OutputCaptureExtension.class)
class RestTariffClientTest {
    private static final String BASE_URL = "http://tariff-service:8082";

    private MockRestServiceServer server;
    private RestTariffClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build(); // must be bound before build()
        client = new RestTariffClient(builder.build(), new ManifestMapper());
    }

    @Test
    void knownCodeReturnsTheMappedTariff() {
        server.expect(requestTo(BASE_URL + "/tariffs/TRF-1"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"tariffCode":"TRF-1","serviceName":"Standard","baseFee":4.50,
                         "pricePerKg":1.20,"fuelSurchargeRate":0.10,"transitDays":2}
                        """, MediaType.APPLICATION_JSON));

        Optional<Tariff> result = client.findTariff("TRF-1");

        assertThat(result).isPresent();
        Tariff tariff = result.get();
        assertThat(tariff.code()).isEqualTo("TRF-1");
        assertThat(tariff.serviceName()).isEqualTo("Standard");
        assertThat(tariff.baseFee()).isEqualByComparingTo("4.50");
        assertThat(tariff.pricePerKg()).isEqualByComparingTo("1.20");
        assertThat(tariff.fuelSurchargeRate()).isEqualByComparingTo("0.10");
        server.verify();
    }

    @Test
    void unknownCodeGivesEmptyInsteadOfAnException() {
        server.expect(requestTo(BASE_URL + "/tariffs/TRF-350"))
                .andRespond(withResourceNotFound()); // 404

        assertThat(client.findTariff("TRF-350")).isEmpty();
        server.verify();
    }

    @Test
    void serverErrorGivesEmptyInsteadOfAnException() {
        server.expect(requestTo(BASE_URL + "/tariffs/TRF-1"))
                .andRespond(withServerError()); // 500

        assertThat(client.findTariff("TRF-1")).isEmpty();
        server.verify();
    }

    // 2a
    @Test
    void notFoundIsLoggedWithItsStatus(CapturedOutput output) {
        server.expect(requestTo(BASE_URL + "/tariffs/TRF-350"))
                .andRespond(withResourceNotFound());

        client.findTariff("TRF-350");

        assertThat(output).contains("TRF-350").contains("404");
    }

    @Test
    void serverErrorIsLoggedWithItsStatus(CapturedOutput output) {
        server.expect(requestTo(BASE_URL + "/tariffs/TRF-1"))
                .andRespond(withServerError());

        client.findTariff("TRF-1");

        assertThat(output).contains("TRF-1").contains("500");
    }
}