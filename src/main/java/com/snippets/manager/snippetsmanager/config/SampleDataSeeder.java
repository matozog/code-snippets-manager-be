package com.snippets.manager.snippetsmanager.config;

import com.snippets.manager.snippetsmanager.dto.CodeSnippetRequest;
import com.snippets.manager.snippetsmanager.services.CodeSnippetService;
import com.snippets.manager.snippetsmanager.services.UserCreatedEvent;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

/**
 * Gives every new user sample snippets, tagged "Example", so the application is not empty after the first sign-in.
 * Snippets need an owner and users exist only after signing in, so this cannot be done on application start.
 */
@Component
@ConditionalOnProperty("app.sample-snippets.enabled")
public class SampleDataSeeder {

    private final CodeSnippetService codeSnippetService;
    private final List<CodeSnippetRequest> sampleSnippets;

    public SampleDataSeeder(CodeSnippetService codeSnippetService, JsonMapper jsonMapper, Validator validator,
                            @Value("classpath:samples/sample-snippets.json") Resource sampleSnippetsFile)
            throws IOException {
        this.codeSnippetService = codeSnippetService;
        // read and validated on startup, so an invalid file fails the deployment instead of the first sign-in of a new user
        try (InputStream json = sampleSnippetsFile.getInputStream()) {
            this.sampleSnippets = List.of(jsonMapper.readValue(json, CodeSnippetRequest[].class));
        }
        for (CodeSnippetRequest snippet : sampleSnippets) {
            Set<ConstraintViolation<CodeSnippetRequest>> violations = validator.validate(snippet);
            if (!violations.isEmpty()) {
                throw new ConstraintViolationException("Invalid sample snippet '" + snippet.name() + "'", violations);
            }
        }
    }

    // synchronous on purpose: joins the transaction that creates the user
    @EventListener
    public void createSampleSnippets(UserCreatedEvent event) {
        sampleSnippets.forEach(snippet -> codeSnippetService.create(snippet, event.user()));
    }
}
