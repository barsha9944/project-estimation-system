package com.projectestimation.backend.pmp.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.projectestimation.backend.common.ai.GeminiClient;
import com.projectestimation.backend.common.ai.gateway.AiGateway;
import com.projectestimation.backend.estimation.model.EstimationUseCase;
import com.projectestimation.backend.opportunity.model.Opportunity;

@Service
public class GeminiPmpOrchestrator {

    /*
     * The PMP is a large document.
     * Use a larger output limit so that Gemini does not truncate
     * the generated JSON.
     */
    private static final int MAX_OUTPUT_TOKENS = 16384;

//    private final GeminiClient geminiClient;
    
    private final AiGateway aiGateway;

    public GeminiPmpOrchestrator(AiGateway aiGateway) {
        this.aiGateway = aiGateway;
    }

    public String generate(
            Opportunity opportunity,
            List<EstimationUseCase> useCases
    ) {

        String prompt = buildPrompt(
                opportunity,
                useCases
        );

        return aiGateway.generateJsonContent(
                prompt,
                MAX_OUTPUT_TOKENS
        );
    }

    private String buildPrompt(
            Opportunity opportunity,
            List<EstimationUseCase> useCases
    ) {

        StringBuilder useCaseContext = new StringBuilder();

        if (useCases != null && !useCases.isEmpty()) {

            for (EstimationUseCase useCase : useCases) {

                useCaseContext
                        .append("- ")
                        .append(safe(useCase.getUseCaseName()))
                        .append(" | Complexity: ")
                        .append(safe(useCase.getComplexity()))
                        .append("\n");
            }

        } else {

            useCaseContext.append(
                    "No existing use cases are available."
            );
        }

        return loadPromptTemplate().formatted(
                        safe(opportunity.getOpportunityName()),
                        safe(opportunity.getImplementationType()),
                        safe(opportunity.getPriority()),
                        safe(opportunity.getRequirementSummary()),
                        safe(opportunity.getComponents()),
                        useCaseContext
                );
    }

    private String loadPromptTemplate() {
        ClassPathResource resource = new ClassPathResource("PMP/pmp-prompt.txt");
        try (InputStream is = resource.getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to load PMP prompt template from classpath: PMP/pmp-prompt.txt", ex);
        }
    }

    private String safe(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
