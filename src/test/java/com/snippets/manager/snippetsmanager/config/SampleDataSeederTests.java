package com.snippets.manager.snippetsmanager.config;

import com.jayway.jsonpath.JsonPath;
import com.snippets.manager.snippetsmanager.TestcontainersConfiguration;
import com.snippets.manager.snippetsmanager.repositories.AppUserRepository;
import com.snippets.manager.snippetsmanager.services.CodeSnippetService;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.snippets.manager.snippetsmanager.TestUsers.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Not transactional, unlike other tests: the commit of the user together with the samples is what is being tested.
 * Every test uses its own users, so they do not affect each other.
 */
@SpringBootTest(properties = "app.sample-snippets.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SampleDataSeederTests {

    private static final String SNIPPETS_URL = "/api/code-snippets";
    private static final int SAMPLE_COUNT = 6;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private Validator validator;

    @MockitoSpyBean
    private CodeSnippetService codeSnippetService;

    @Test
    void newUserGetsSampleSnippetsOnlyOnce() throws Exception {
        RequestPostProcessor dave = user("google-sub-dave", "dave@example.com", "Dave");

        List<Integer> ids = snippetIds(dave);

        assertThat(ids).hasSize(SAMPLE_COUNT);
        assertThat(snippetIds(dave)).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void everySampleIsTaggedAsExample() throws Exception {
        mockMvc.perform(get(SNIPPETS_URL).with(user("google-sub-judy", "judy@example.com", "Judy")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].tags[?(@.name == 'Example')]", hasSize(SAMPLE_COUNT)));
    }

    @Test
    void deletedSampleDoesNotComeBack() throws Exception {
        RequestPostProcessor erin = user("google-sub-erin", "erin@example.com", "Erin");
        Integer deleted = snippetIds(erin).getFirst();

        mockMvc.perform(delete(SNIPPETS_URL + "/" + deleted).with(erin)).andExpect(status().isNoContent());

        assertThat(snippetIds(erin)).hasSize(SAMPLE_COUNT - 1).doesNotContain(deleted);
    }

    @Test
    void everyUserGetsOwnCopies() throws Exception {
        List<Integer> frankIds = snippetIds(user("google-sub-frank", "frank@example.com", "Frank"));
        List<Integer> graceIds = snippetIds(user("google-sub-grace", "grace@example.com", "Grace"));

        assertThat(graceIds).hasSize(SAMPLE_COUNT).doesNotContainAnyElementsOf(frankIds);
    }

    @Test
    void parallelFirstRequestsAllSeeTheSameSamples() throws Exception {
        int requests = 4;
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(requests)) {
            List<Future<List<Integer>>> responses = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                responses.add(executor.submit(() -> {
                    start.await();
                    return snippetIds(user("google-sub-heidi", "heidi@example.com", "Heidi"));
                }));
            }
            start.countDown();

            List<Integer> expected = responses.getFirst().get();
            assertThat(expected).hasSize(SAMPLE_COUNT);
            for (Future<List<Integer>> response : responses) {
                assertThat(response.get()).containsExactlyInAnyOrderElementsOf(expected);
            }
        }
    }

    @Test
    void failureWhileCreatingSamplesRollsBackUserAndNextRequestRetries() throws Exception {
        RequestPostProcessor kate = user("google-sub-kate", "kate@example.com", "Kate");
        // the first sample is already saved when the second one fails
        doCallRealMethod()
                .doThrow(new DataAccessResourceFailureException("connection lost"))
                .doCallRealMethod()
                .when(codeSnippetService).create(any(), any());

        assertThatThrownBy(() -> mockMvc.perform(get(SNIPPETS_URL).with(kate)))
                .hasRootCauseInstanceOf(DataAccessResourceFailureException.class);
        assertThat(appUserRepository.findByGoogleSub("google-sub-kate")).isEmpty();

        assertThat(snippetIds(kate)).hasSize(SAMPLE_COUNT);
    }

    @Test
    void invalidSampleIsRejectedOnStartup() {
        Resource tooLongType = new ByteArrayResource("[{\"name\": \"Sample\", \"type\": \"%s\"}]"
                .formatted("x".repeat(256)).getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> new SampleDataSeeder(codeSnippetService, jsonMapper, validator, tooLongType))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("Sample");
    }

    private List<Integer> snippetIds(RequestPostProcessor user) throws Exception {
        String body = mockMvc.perform(get(SNIPPETS_URL).with(user))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[*].idSnippet");
    }
}
