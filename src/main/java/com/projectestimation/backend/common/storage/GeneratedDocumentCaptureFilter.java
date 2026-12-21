package com.projectestimation.backend.common.storage;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Captures document bytes produced by Opportunity workflow requests for their HTTP response. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class GeneratedDocumentCaptureFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();
        boolean changesOrGenerates = "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method);
        boolean generatedDownload = "GET".equalsIgnoreCase(method) && path.endsWith("/download");
        boolean opportunityWorkflow = (path.matches(".*/opportunities/\\d+/.*")
                && (changesOrGenerates || generatedDownload)
                || path.startsWith("/api/v1/opportunities/calculate/") && changesOrGenerates
                || path.startsWith("/api/v1/project-metrics/") && generatedDownload)
                && !path.contains("/upload")
                && !path.contains("/requirmentdocument");

        if (opportunityWorkflow) GeneratedDocumentCapture.begin();
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (opportunityWorkflow) GeneratedDocumentCapture.clear();
        }
    }
}
