package de.campusshop.dispatch.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;

import de.campusshop.dispatch.repository.ManifestArchive;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drives the whole API in-process with the {@code inmemory} profile (in-memory S3 and DynamoDB
 * replacements) and simulated tariffs, so no Docker is needed.
 */
@SpringBootTest(properties = "tariff-service.mode=simulation")
@ActiveProfiles("inmemory")
@AutoConfigureMockMvc
class ShipmentApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ManifestArchive archive;   // the in-memory S3 replacement, to check the object directly

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void registerReadListAndDelete() throws Exception {
        String body = """
                {
                  "manifestNo": "11111111-1111-4111-8111-111111111111",
                  "carrier": { "carrierId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                  "dispatchDate": "2026-11-20",
                  "parcels": [ { "tariffCode": "TRF-1", "weightKg": 2.5 }, { "tariffCode": "TRF-2", "weightKg": 0.8 } ],
                  "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """;

        String response = mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parcelCount").value(2))
                .andExpect(jsonPath("$.totalCharge").value(16.99))
                .andReturn().getResponse().getContentAsString();
        String ref = JsonPath.read(response, "$.shipmentRef");

        mvc.perform(get("/shipments/{ref}", ref))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shipmentRef").value(ref));

        mvc.perform(get("/shipments/{ref}/manifest", ref))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.carrierInternalNotes").value("must be preserved in the archived manifest"));

        mvc.perform(get("/carriers/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa/shipments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].shipmentRef").value(ref));

        mvc.perform(delete("/shipments/{ref}", ref))
                .andExpect(status().isNoContent());

        mvc.perform(get("/shipments/{ref}", ref))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidManifestsAreRejected() throws Exception {
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("""
                        { "manifestNo": "22222222-2222-4222-8222-222222222221",
                          "carrier": { "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                          "dispatchDate": "2026-11-20",
                          "parcels": [ { "tariffCode": "TRF-1", "weightKg": 1 } ] }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("""
                        { "manifestNo": "22222222-2222-4222-8222-222222222222",
                          "carrier": { "carrierId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "name": "Campus Couriers", "contactEmail": "not-an-email" },
                          "dispatchDate": "2026-11-20",
                          "parcels": [ { "tariffCode": "TRF-1", "weightKg": 1 } ] }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("""
                        { "manifestNo": "22222222-2222-4222-8222-222222222223",
                          "carrier": { "carrierId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                          "dispatchDate": "2026-11-20",
                          "parcels": [] }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("""
                        { "manifestNo": "22222222-2222-4222-8222-222222222224",
                          "carrier": { "carrierId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                          "dispatchDate": "2026-11-20",
                          "parcels": [ { "tariffCode": "TRF-1", "weightKg": 0 } ] }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void duplicateManifestIsAConflict() throws Exception {
        String body = """
                {
                  "manifestNo": "33333333-3333-4333-8333-333333333333",
                  "carrier": { "carrierId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc", "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                  "dispatchDate": "2026-11-20",
                  "parcels": [ { "tariffCode": "TRF-1", "weightKg": 2.5 } ]
                }
                """;

        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_MANIFEST"));
    }

    // T6 (R3): one invalid class per request (equivalence partitioning); each is rejected and nothing is stored
    private static final String T6_CARRIER = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";

    private static String manifestWith(String manifestNo, String dispatchDate, String parcels) {
        return """
                { "manifestNo": "%s",
                  "carrier": { "carrierId": "%s", "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                  "dispatchDate": %s,
                  "parcels": %s }
                """.formatted(manifestNo, T6_CARRIER, dispatchDate, parcels);
    }

    static Stream<Arguments> invalidManifestClasses() {
        return Stream.of(
                Arguments.of("blank tariffCode",
                        manifestWith("44444444-4444-4444-8444-444444444441", "\"2026-11-20\"",
                                "[ { \"tariffCode\": \"\", \"weightKg\": 1 } ]"), "VALIDATION_FAILED"),
                Arguments.of("null parcel in the list",
                        manifestWith("44444444-4444-4444-8444-444444444442", "\"2026-11-20\"", "[ null ]"),
                        "VALIDATION_FAILED"),
                Arguments.of("negative weight",
                        manifestWith("44444444-4444-4444-8444-444444444443", "\"2026-11-20\"",
                                "[ { \"tariffCode\": \"TRF-1\", \"weightKg\": -1 } ]"), "VALIDATION_FAILED"),
                Arguments.of("dispatchDate in the wrong format",
                        manifestWith("44444444-4444-4444-8444-444444444444", "\"20/11/2026\"",
                                "[ { \"tariffCode\": \"TRF-1\", \"weightKg\": 1 } ]"), "VALIDATION_FAILED"),
                Arguments.of("body is not JSON", "{ not json", "MALFORMED_MANIFEST"));
    }

    @ParameterizedTest(name = "rejects: {0}")
    @MethodSource("invalidManifestClasses")
    void invalidManifestClassIsRejectedAndNothingStored(String label, String body, String errorCode) throws Exception {
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value(errorCode));

        mvc.perform(get("/carriers/{id}/shipments", T6_CARRIER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));   // nothing was stored
    }

    // T7 (R10): delete removes the archived manifest too; unknown refs give 404 on every endpoint
    @Test
    void deleteRemovesTheArchivedManifestAndUnknownRefsAre404() throws Exception {
        String body = """
                {
                  "manifestNo": "55555555-5555-4555-8555-555555555555",
                  "carrier": { "carrierId": "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                  "dispatchDate": "2026-11-20",
                  "parcels": [ { "tariffCode": "TRF-1", "weightKg": 1 } ]
                }
                """;
        String response = mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String ref = JsonPath.read(response, "$.shipmentRef");
        String key = JsonPath.read(response, "$.manifestKey");
        assertThat(archive.fetch(key)).isPresent();          // archived after registration

        mvc.perform(delete("/shipments/{ref}", ref)).andExpect(status().isNoContent());

        assertThat(archive.fetch(key)).isEmpty();            // the S3 object itself is gone
        mvc.perform(get("/shipments/{ref}/manifest", ref))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHIPMENT_NOT_FOUND"));

        String unknown = "00000000-0000-4000-8000-000000000000";
        mvc.perform(get("/shipments/{ref}/manifest", unknown))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHIPMENT_NOT_FOUND"));
        mvc.perform(delete("/shipments/{ref}", unknown))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHIPMENT_NOT_FOUND"));
    }

    // Kills the PIT survivor in ManifestReader.describe: a validation error must say which field is wrong and why
    @Test
    void validationErrorNamesTheFieldAndTheProblem() throws Exception {
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("""
                        { "manifestNo": "66666666-6666-4666-8666-666666666666",
                          "carrier": { "name": "Campus Couriers", "contactEmail": "ops@campus-couriers.example" },
                          "dispatchDate": "2026-11-20",
                          "parcels": [ { "tariffCode": "TRF-1", "weightKg": 1 } ] }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0]").value(org.hamcrest.Matchers.containsString("carrier.carrierId")))
                .andExpect(jsonPath("$.violations[0]").value(org.hamcrest.Matchers.containsString("must not be blank")));
    }

}