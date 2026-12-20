package com.kedar.kapse.platform_core.exception;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #8: a 500 must not show the raw exception text to the caller.
 * The caller gets a generic message plus an errorId; the log gets the same errorId and the full stack trace.
 * 4xx responses keep their messages unchanged.
 */
class GlobalExceptionHandlerTest {

    /** The real message from GET /api/test in access-security (see issue #8). */
    private static final String INTERNAL_TEXT =
            "Cannot invoke \"org.springframework.security.oauth2.jwt.Jwt.getClaimAsString(String)\" because \"jwt\" is null";

    @RestController
    static class ThrowingController {
        @GetMapping("/runtime") void runtime() { throw new NullPointerException(INTERNAL_TEXT); }
        @GetMapping("/checked") void checked() throws Exception { throw new Exception("connection to db-host:5432 refused"); }
        @GetMapping("/conflict") void conflict() { throw new IllegalArgumentException("A staff member with email 'test@example.com' already exists"); }
        @GetMapping("/unprocessable") void unprocessable() { throw new IllegalStateException("Invoice is already paid"); }
        @GetMapping("/not-found") void notFound() { throw new EntityNotFoundException("Invoice not found"); }
        @GetMapping("/bad-request") void badRequest() { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown payment method BITCOIN"); }
    }

    private MockMvc mockMvc;
    private Logger handlerLogger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        handlerLogger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        logs = new ListAppender<>();
        logs.start();
        handlerLogger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        handlerLogger.detachAppender(logs);
    }

    private String errorIdOf(String path) throws Exception {
        String json = mockMvc.perform(get(path)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.errorId");
    }

    // ---------- issue #8: 500s ----------

    @Test
    void runtimeException_hidesTheRawMessage_andReturnsAnErrorId() throws Exception {
        String json = mockMvc.perform(get("/runtime"))
                .andExpect(status().isInternalServerError())
                .andReturn().getResponse().getContentAsString();

        String message = JsonPath.read(json, "$.message");
        assertThat(message).doesNotContain("jwt").doesNotContain("org.springframework").doesNotContain("Cannot invoke");
        String errorId = JsonPath.read(json, "$.errorId");
        assertThat(errorId).matches("[0-9a-f]{8}");
        assertThat(message).contains(errorId);
    }

    @Test
    void runtimeException_logsTheSameErrorId_withTheFullStackTrace() throws Exception {
        String errorId = errorIdOf("/runtime");

        assertThat(logs.list)
                .filteredOn(e -> e.getLevel() == Level.ERROR && e.getFormattedMessage().contains(errorId))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.getThrowableProxy()).isNotNull();
                    assertThat(e.getThrowableProxy().getMessage()).isEqualTo(INTERNAL_TEXT);
                });
    }

    @Test
    void checkedException_hidesTheRawMessage_andReturnsAnErrorId() throws Exception {
        String json = mockMvc.perform(get("/checked"))
                .andExpect(status().isInternalServerError())
                .andReturn().getResponse().getContentAsString();

        String message = JsonPath.read(json, "$.message");
        String errorId = JsonPath.read(json, "$.errorId");
        assertThat(message).doesNotContain("db-host");
        assertThat(message).contains(errorId);
    }

    @Test
    void every500_getsItsOwnErrorId() throws Exception {
        assertThat(errorIdOf("/runtime")).isNotEqualTo(errorIdOf("/runtime"));
    }

    // ---------- unchanged: 4xx keep their messages ----------

    @Test
    void illegalArgument_isStill409_withItsMessage() throws Exception {
        mockMvc.perform(get("/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A staff member with email 'test@example.com' already exists"));
    }

    @Test
    void illegalState_isStill422_withItsMessage() throws Exception {
        mockMvc.perform(get("/unprocessable"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("Invoice is already paid"));
    }

    @Test
    void entityNotFound_isStill404_withItsMessage() throws Exception {
        mockMvc.perform(get("/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Invoice not found"));
    }

    @Test
    void responseStatus400_isStill400_withItsMessage() throws Exception {
        mockMvc.perform(get("/bad-request"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown payment method BITCOIN"));
    }
}
