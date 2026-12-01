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
}