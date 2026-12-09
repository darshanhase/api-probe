package com.apiprobe.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.apiprobe.dto.ExecuteRequestDto;
import com.apiprobe.dto.ExecuteResponseDto;
import com.apiprobe.service.HttpExecutionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Endpoint that actually performs HTTP calls on behalf of the browser.
 *
 * The frontend POSTs the complete request configuration as JSON; the
 * backend uses java.net.http.HttpClient to reach the target API. Calling
 * the target directly from the browser would hit CORS restrictions and
 * would hide the backend HTTP logic we want to learn.
 */
@RestController
@RequestMapping("/api/requests")
@Tag(name = "Request execution", description = "Execute HTTP requests against external APIs")
public class RequestController {

    private final HttpExecutionService httpExecutionService;

    public RequestController(HttpExecutionService httpExecutionService) {
        this.httpExecutionService = httpExecutionService;
    }

    @Operation(summary = "Execute one configured HTTP request",
            description = "Resolves environment variables, applies authentication, sends the request, "
                    + "evaluates assertions and stores sanitized history.")
    @PostMapping("/execute")
    public ExecuteResponseDto execute(@Valid @RequestBody ExecuteRequestDto request) {
        return httpExecutionService.execute(request);
    }
}
