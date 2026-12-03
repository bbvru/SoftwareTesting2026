package de.campusshop.dispatch.controller;

import de.campusshop.dispatch.service.ShipmentQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T10 (Q3): every error reaches the client as the same ProblemReport shape,
 * with a stable errorCode, and no internal details (stack traces, class names, hosts) leak.
 */
@SpringBootTest(properties = "tariff-service.mode=simulation")
@ActiveProfiles("inmemory")
@AutoConfigureMockMvc
class ErrorResponseTest {

    @Autowired
    private MockMvc mvc;

    @MockitoSpyBean
    private ShipmentQueryService queries;   // real service, but one call can be made to fail

    /** The uniform ProblemReport shape, and nothing that looks like a stack trace. */
    private static void isProblemReport(ResultActions result, String errorCode) throws Exception {
        result.andExpect(jsonPath("$.errorCode").value(errorCode))
                .andExpect(jsonPath("$.detail").exists())
                .andExpect(jsonPath("$.occurredAt").exists())
                .andExpect(jsonPath("$.path").exists())
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(content().string(not(containsString("at de.campusshop"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    void unknownShipmentIs404() throws Exception {
        isProblemReport(mvc.perform(get("/shipments/{ref}", "00000000-0000-4000-8000-000000000000"))
                .andExpect(status().isNotFound()), "SHIPMENT_NOT_FOUND");
    }

    @Test
    void unexpectedFailureIs500WithoutInternalDetails() throws Exception {
        doThrow(new IllegalStateException("S3 bucket campusshop-dispatch-manifests unreachable at http://localstack:4566"))
                .when(queries).find("boom");

        isProblemReport(mvc.perform(get("/shipments/{ref}", "boom"))
                        .andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.detail").value("Unexpected server error"))
                        .andExpect(content().string(not(containsString("localstack"))))
                        .andExpect(content().string(not(containsString("campusshop-dispatch-manifests")))),
                "INTERNAL_ERROR");
    }

    @Test
    void nonJsonBodyIs400Malformed() throws Exception {
        isProblemReport(mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("{ not json"))
                .andExpect(status().isBadRequest()), "MALFORMED_MANIFEST");
    }

    @Test
    void wrongMethodIs405Rejected() throws Exception {
        isProblemReport(mvc.perform(put("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed()), "REQUEST_REJECTED");
    }
}