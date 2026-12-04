package com.awannada.filmrecommender.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedWriter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.awannada.filmrecommender.DiscoveryOutcome;
import com.awannada.filmrecommender.FilmRecommenderApplication;
import com.awannada.filmrecommender.MovieCatalogSeeder;
import com.awannada.filmrecommender.MovieDiscoveryService;
import com.awannada.filmrecommender.MovieRecommendationService;
import com.awannada.filmrecommender.MovieRepository;
import com.awannada.filmrecommender.RecommendationForm;
import com.awannada.filmrecommender.RecommendationOutcome;
import com.awannada.filmrecommender.RecommendationRequestRepository;
import com.awannada.filmrecommender.DiscoveryRequestRepository;
import com.awannada.filmrecommender.SpringAiMovieDiscoveryClient;
import com.awannada.filmrecommender.SpringAiMovieSelectionClient;
import com.awannada.filmrecommender.benchmark.ScriptedOllamaProvider.PayloadProfile;
import com.awannada.filmrecommender.benchmark.ScriptedOllamaProvider.Scenario;
import com.awannada.filmrecommender.guard.FailureKind;
import com.awannada.filmrecommender.guard.GuardException;
import com.awannada.filmrecommender.guard.GuardObservations;
import com.awannada.filmrecommender.guard.GuardPolicy;
import com.awannada.filmrecommender.guard.GuardTelemetryRecorder;
import com.awannada.filmrecommender.guard.GuardTelemetryRecorder.RecordedObservation;
import com.awannada.filmrecommender.guard.GuardedClientHttpConnector;
import com.awannada.filmrecommender.guard.GuardedClientHttpRequestFactory;
import com.awannada.filmrecommender.guard.PlainJdkOllamaGuardClient;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Master benchmark harness replicating Paper A's four empirical evaluations on Spring AI 2.0.0's
 * Native Ollama {@code /api/chat} protocol and integrating end-to-end validation with
 * {@code AI Film Recommender}. Run via:
 * {@code .\mvnw.cmd test -Dtest=ReliabilityBenchmarkRunnerTest -Dbenchmark.run=true}
 */
@SpringBootTest(classes = FilmRecommenderApplication.class)
@ActiveProfiles("test")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class ReliabilityBenchmarkRunnerTest {

	private static final Path RESULTS_DIR = Paths.get("..", "results").normalize().toAbsolutePath();

	private static final List<Scenario> SYNC_SCENARIOS = List.of(
			Scenario.S01_HAPPY_PATH,
			Scenario.S02_TRANSIENT_500_THEN_200,
			Scenario.S03_PERSISTENT_503,
			Scenario.S04_RATE_LIMIT_429_THEN_200,
			Scenario.S05_PERSISTENT_429,
			Scenario.S06_CLIENT_ERROR_400,
			Scenario.S07_AUTH_ERROR_401,
			Scenario.S08_TRANSIENT_SILENCE_THEN_200,
			Scenario.S09_HTTP_200_NON_JSON,
			Scenario.S10_HTTP_200_EMPTY_CONTENT,
			Scenario.S14_PERMANENT_HANG
	);

	private static final List<Scenario> STREAM_SCENARIOS = List.of(Scenario.values());

	@Autowired
	private MovieRepository movieRepository;

	@Autowired
	private RecommendationRequestRepository recommendationRequestRepository;

	@Autowired
	private DiscoveryRequestRepository discoveryRequestRepository;

	@Autowired
	private com.awannada.filmrecommender.DiscoverySuggestionRepository discoverySuggestionRepository;

	@Test
	void runAllFourEmpiricalExperiments() throws Exception {
		Files.createDirectories(RESULTS_DIR);

		try (ScriptedOllamaProvider provider = new ScriptedOllamaProvider()) {
			provider.setTimings(5_000L, 5_500L, 1_500L, 2);

			runExperimentA_ContractBenchmark(provider);
			runExperimentB_FilmRecommenderE2E(provider);
			runExperimentD_MicrosecondOverhead(provider);
		}

		runExperimentC_LiveLocalOllama();
		writeEnvironmentInfo();
	}

	@Test
	@EnabledIfSystemProperty(named = "benchmark.bd", matches = "true")
	void runExperimentsBAndDOnly() throws Exception {
		Files.createDirectories(RESULTS_DIR);
		try (ScriptedOllamaProvider provider = new ScriptedOllamaProvider()) {
			provider.setTimings(5_000L, 5_500L, 1_500L, 2);
			runExperimentB_FilmRecommenderE2E(provider);
			runExperimentD_MicrosecondOverhead(provider);
		}
		writeEnvironmentInfo();
	}

	// =========================================================================
	// EXPERIMENT A: 6-CLAUSE RELIABILITY CONTRACT BENCHMARK
	// =========================================================================

	private record SetupBundle(
			String setupId,
			OllamaChatModel chatModel,
			PlainJdkOllamaGuardClient plainClient,
			GuardTelemetryRecorder recorder,
			boolean usesGuard,
			Duration explicitTotalStreamTimeout) {
	}

	private record CellRunOutcome(
			String setup,
			String mode,
			Scenario scenario,
			int repetition,
			String outcome,
			String responseSnippet,
			String errorClass,
			String observedGuardKind,
			int serverAttempts,
			double minGapMs,
			double maxGapMs,
			double elapsedMs,
			boolean watchdogTimedOut,
			boolean c1Applies, boolean c1Pass,
			boolean c2Applies, boolean c2Pass,
			boolean c3Applies, boolean c3Pass,
			boolean c4Applies, boolean c4Pass,
			boolean c5Applies, boolean c5Pass,
			boolean c6Applies, boolean c6Pass) {
	}

	private void runExperimentA_ContractBenchmark(ScriptedOllamaProvider provider) throws IOException {
		String baseUrl = provider.getBaseUrl();
		List<SetupBundle> setups = List.of(
				buildSpringAiDefaultsSetup(baseUrl),
				buildSpringAiExplicitSetup(baseUrl),
				buildSpringAiGuardSetup(baseUrl, GuardPolicy.benchmark()),
				buildPlainGuardSetup(GuardPolicy.benchmark())
		);

		List<CellRunOutcome> allRuns = new ArrayList<>();
		for (SetupBundle setup : setups) {
			for (String mode : List.of("sync", "stream")) {
				List<Scenario> scenarios = "sync".equals(mode) ? SYNC_SCENARIOS : STREAM_SCENARIOS;
				for (Scenario scenario : scenarios) {
					int reps = (scenario == Scenario.S14_PERMANENT_HANG || scenario == Scenario.S15_SLOW_FIRST_TOKEN
							|| scenario == Scenario.S13_SLOW_LIVE_STREAM
							|| (scenario == Scenario.S03_PERSISTENT_503 && "spring_ai_defaults".equals(setup.setupId())))
							? 1 : 3;
					if (scenario == Scenario.S14_PERMANENT_HANG) {
						provider.setTimings(12_000L, 5_500L, 1_500L, 2);
					}
					else {
						provider.setTimings(5_000L, 5_500L, 1_500L, 2);
					}
					for (int rep = 1; rep <= reps; rep++) {
						CellRunOutcome row = executeSingleCellRep(provider, setup, mode, scenario, rep);
						allRuns.add(row);
						System.out.printf(Locale.US, "[ExpA] %s | %s | %s #%d -> %s (attempts=%d, %.0fms, c1=%s,c2=%s,c3=%s,c4=%s,c5=%s,c6=%s)%n",
								setup.setupId(), mode, scenario.name(), rep, row.outcome(), row.serverAttempts(), row.elapsedMs(),
								row.c1Pass(), row.c2Pass(), row.c3Pass(), row.c4Pass(), row.c5Pass(), row.c6Pass());
					}
				}
			}
		}

		writeContractMatrixCsv(allRuns);
		writeContractSummaryCsv(allRuns);

		// S15 Sensitivity run with tau_1 = 8 s (proving S15 passes in 1 attempt while slow stream gap stays tau_i=4 s)
		provider.setTimings(5_000L, 5_500L, 1_500L, 2);
		GuardPolicy relaxedTau1 = GuardPolicy.benchmark().withFirstEventTimeout(Duration.ofSeconds(8));
		List<CellRunOutcome> sensitivityRuns = new ArrayList<>();
		for (SetupBundle s15Setup : List.of(
				buildSpringAiGuardSetup(baseUrl, relaxedTau1),
				buildPlainGuardSetup(relaxedTau1))) {
			sensitivityRuns.add(executeSingleCellRep(provider, s15Setup, "stream", Scenario.S15_SLOW_FIRST_TOKEN, 1));
		}
		writeS15SensitivityCsv(sensitivityRuns);
	}

	private SetupBundle buildSpringAiDefaultsSetup(String baseUrl) {
		GuardTelemetryRecorder recorder = new GuardTelemetryRecorder();
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);

		OllamaApi api = OllamaApi.builder().baseUrl(baseUrl).build();
		OllamaChatModel model = OllamaChatModel.builder()
				.ollamaApi(api)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).build())
				.observationRegistry(registry)
				.retryTemplate(RetryUtils.DEFAULT_RETRY_TEMPLATE)
				.build();
		return new SetupBundle("spring_ai_defaults", model, null, recorder, false, null);
	}

	private SetupBundle buildSpringAiExplicitSetup(String baseUrl) {
		GuardTelemetryRecorder recorder = new GuardTelemetryRecorder();
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);

		HttpClient jdkClient = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.connectTimeout(Duration.ofSeconds(3))
				.build();
		JdkClientHttpRequestFactory syncFactory = new JdkClientHttpRequestFactory(jdkClient);
		syncFactory.setReadTimeout(Duration.ofSeconds(3));

		reactor.netty.http.client.HttpClient nettyClient = reactor.netty.http.client.HttpClient.create()
				.responseTimeout(Duration.ofSeconds(3));

		OllamaApi api = OllamaApi.builder()
				.baseUrl(baseUrl)
				.restClientBuilder(RestClient.builder().requestFactory(syncFactory))
				.webClientBuilder(WebClient.builder().clientConnector(new ReactorClientHttpConnector(nettyClient)))
				.responseErrorHandler(RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER)
				.build();

		RetryTemplate explicitRetry = new RetryTemplate(RetryPolicy.builder()
				.maxRetries(2)
				.includes(TransientAiException.class, ResourceAccessException.class)
				.delay(Duration.ofMillis(500))
				.multiplier(2.0)
				.maxDelay(Duration.ofSeconds(8))
				.build());

		OllamaChatModel model = OllamaChatModel.builder()
				.ollamaApi(api)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).build())
				.observationRegistry(registry)
				.retryTemplate(explicitRetry)
				.build();
		return new SetupBundle("spring_ai_explicit", model, null, recorder, false, null);
	}

	private SetupBundle buildSpringAiGuardSetup(String baseUrl, GuardPolicy policy) {
		GuardTelemetryRecorder recorder = new GuardTelemetryRecorder();
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);

		OllamaApi api = OllamaApi.builder()
				.baseUrl(baseUrl)
				.restClientBuilder(RestClient.builder()
						.requestFactory(new GuardedClientHttpRequestFactory(policy, registry)))
				.webClientBuilder(WebClient.builder()
						.clientConnector(new GuardedClientHttpConnector(policy, registry)))
				.responseErrorHandler(RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER)
				.build();

		OllamaChatModel model = OllamaChatModel.builder()
				.ollamaApi(api)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).build())
				.observationRegistry(registry)
				.retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
				.build();
		return new SetupBundle("spring_ai_guard", model, null, recorder, true, null);
	}

	private SetupBundle buildPlainGuardSetup(GuardPolicy policy) {
		GuardTelemetryRecorder recorder = new GuardTelemetryRecorder();
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);
		PlainJdkOllamaGuardClient plain = new PlainJdkOllamaGuardClient(policy, registry);
		return new SetupBundle("plain_guard", null, plain, recorder, true, null);
	}

	private CellRunOutcome executeSingleCellRep(
			ScriptedOllamaProvider provider,
			SetupBundle setup,
			String mode,
			Scenario scenario,
			int rep) {

		setup.recorder().clear();
		provider.reset(scenario, PayloadProfile.BENCHMARK_TEXT);

		String outcome = "failure";
		String snippet = "";
		String errorClass = "";
		String observedGuardKind = "";
		boolean watchdogTimedOut = false;

		long startNanos = System.nanoTime();
		ExecutorService runner = Executors.newSingleThreadExecutor();
		try {
			Callable<String> task = () -> invokeSetup(provider.getBaseUrl(), setup, mode);
			Future<String> future = runner.submit(task);
			long capMs = "spring_ai_defaults".equals(setup.setupId()) ? 16_000L : 25_000L;
			try {
				String text = future.get(capMs, TimeUnit.MILLISECONDS);
				outcome = "success";
				snippet = text == null ? "" : text.replaceAll("\\s+", " ").trim();
			}
			catch (TimeoutException te) {
				watchdogTimedOut = true;
				future.cancel(true);
				outcome = "failure";
				errorClass = "BenchmarkWatchdogTimeout";
			}
			catch (ExecutionException ee) {
				outcome = "failure";
				Throwable cause = ee.getCause();
				errorClass = cause != null ? cause.getClass().getSimpleName() : "ExecutionException";
				GuardException ge = GuardException.findInChain(cause);
				if (ge != null) {
					observedGuardKind = ge.getKind().tagValue();
				}
			}
			catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
				outcome = "failure";
				errorClass = "InterruptedException";
			}
		}
		finally {
			runner.shutdownNow();
		}
		if ("stream".equals(mode)) {
			try {
				Thread.sleep(60L);
			}
			catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
			}
		}
		double elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0;

		int serverAttempts = provider.getAttemptCount();
		List<Double> gaps = provider.getInterAttemptGapsMs();
		double minGapMs = gaps.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
		double maxGapMs = gaps.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);

		return evaluateClauses(
				setup, mode, scenario, rep, outcome, snippet, errorClass, observedGuardKind,
				serverAttempts, minGapMs, maxGapMs, elapsedMs, watchdogTimedOut);
	}

	private String invokeSetup(String baseUrl, SetupBundle setup, String mode) {
		if (setup.plainClient() != null) {
			URI chatUri = URI.create(baseUrl + "/api/chat");
			if ("sync".equals(mode)) {
				String body = "{\"model\":\"llama3.2:1b\",\"stream\":false,\"messages\":[{\"role\":\"user\",\"content\":\"Say hi\"}]}";
				return setup.plainClient().chatSync(chatUri, body);
			}
			String body = "{\"model\":\"llama3.2:1b\",\"stream\":true,\"messages\":[{\"role\":\"user\",\"content\":\"Say hi\"}]}";
			List<String> frames = setup.plainClient().chatStream(chatUri, body);
			return String.join("", frames);
		}

		Prompt prompt = new Prompt("Say hi");
		if ("sync".equals(mode)) {
			var resp = setup.chatModel().call(prompt);
			return resp.getResult().getOutput().getText();
		}
		var flux = setup.chatModel().stream(prompt)
				.map(r -> r.getResult() != null && r.getResult().getOutput() != null && r.getResult().getOutput().getText() != null
						? r.getResult().getOutput().getText()
						: "");
		if (setup.explicitTotalStreamTimeout() != null) {
			flux = flux.timeout(setup.explicitTotalStreamTimeout());
		}
		List<String> chunks = flux.collectList().block();
		return chunks != null ? String.join("", chunks) : "";
	}

	private CellRunOutcome evaluateClauses(
			SetupBundle setup,
			String mode,
			Scenario scenario,
			int rep,
			String outcome,
			String snippet,
			String errorClass,
			String observedGuardKind,
			int serverAttempts,
			double minGapMs,
			double maxGapMs,
			double elapsedMs,
			boolean watchdogTimedOut) {

		boolean isSuccess = "success".equals(outcome);
		boolean c1Applies = scenario != Scenario.S01_HAPPY_PATH
				&& scenario != Scenario.S13_SLOW_LIVE_STREAM
				&& scenario != Scenario.S15_SLOW_FIRST_TOKEN;
		boolean c1Pass = switch (scenario) {
			case S02_TRANSIENT_500_THEN_200, S04_RATE_LIMIT_429_THEN_200, S08_TRANSIENT_SILENCE_THEN_200 ->
				isSuccess && serverAttempts == 2;
			case S03_PERSISTENT_503, S05_PERSISTENT_429, S14_PERMANENT_HANG ->
				!isSuccess && !watchdogTimedOut && serverAttempts == 3;
			case S06_CLIENT_ERROR_400, S07_AUTH_ERROR_401, S09_HTTP_200_NON_JSON,
				S10_HTTP_200_EMPTY_CONTENT, S11_STREAM_TRUNCATED, S12_STREAM_ERROR_EVENT ->
				!isSuccess && serverAttempts == 1;
			default -> true;
		};

		boolean c2Applies = scenario == Scenario.S04_RATE_LIMIT_429_THEN_200
				|| scenario == Scenario.S05_PERSISTENT_429;
		boolean c2Pass = serverAttempts >= 2 && minGapMs >= 1950.0;

		boolean c3Applies = true;
		boolean c3Pass = switch (scenario) {
			case S01_HAPPY_PATH, S02_TRANSIENT_500_THEN_200, S04_RATE_LIMIT_429_THEN_200,
				S08_TRANSIENT_SILENCE_THEN_200, S13_SLOW_LIVE_STREAM ->
				isSuccess && !snippet.isBlank();
			case S03_PERSISTENT_503, S05_PERSISTENT_429, S06_CLIENT_ERROR_400, S07_AUTH_ERROR_401,
				S09_HTTP_200_NON_JSON, S10_HTTP_200_EMPTY_CONTENT, S11_STREAM_TRUNCATED,
				S12_STREAM_ERROR_EVENT, S14_PERMANENT_HANG ->
				!isSuccess;
			case S15_SLOW_FIRST_TOKEN ->
				true; // Either succeeds cleanly or fails cleanly as no_response without presenting partial as complete
		};

		boolean c4Applies = scenario == Scenario.S08_TRANSIENT_SILENCE_THEN_200
				|| scenario == Scenario.S13_SLOW_LIVE_STREAM
				|| scenario == Scenario.S14_PERMANENT_HANG
				|| scenario == Scenario.S15_SLOW_FIRST_TOKEN;
		boolean c4Pass = switch (scenario) {
			case S08_TRANSIENT_SILENCE_THEN_200 -> isSuccess && elapsedMs < 10_000.0;
			case S13_SLOW_LIVE_STREAM -> isSuccess && !snippet.isBlank();
			case S14_PERMANENT_HANG -> !isSuccess && !watchdogTimedOut && elapsedMs <= 20_000.0;
			case S15_SLOW_FIRST_TOKEN -> isSuccess;
			default -> true;
		};

		boolean c5Applies = true;
		boolean c6Applies = true;
		boolean c5Pass;
		boolean c6Pass;

		if (setup.usesGuard()) {
			List<RecordedObservation> calls = setup.recorder().snapshotByName(GuardObservations.CALL_OBSERVATION_NAME);
			List<RecordedObservation> attempts = setup.recorder().snapshotByName(GuardObservations.ATTEMPT_OBSERVATION_NAME);
			FailureKind expectedKind = expectedFailureKind(scenario);
			if (calls.size() != 1) {
				c5Pass = false;
			}
			else {
				RecordedObservation call = calls.get(0);
				if (isSuccess) {
					c5Pass = "success".equals(call.outcome()) && "none".equals(call.errorType());
				}
				else {
					c5Pass = "failure".equals(call.outcome())
							&& (expectedKind == null || expectedKind.tagValue().equals(call.errorType()));
				}
			}
			c6Pass = !watchdogTimedOut && attempts.size() == serverAttempts;
		}
		else {
			List<RecordedObservation> springOps = setup.recorder().snapshotByName("gen_ai.client.operation");
			if (springOps.isEmpty()) {
				c5Pass = false;
			}
			else {
				RecordedObservation op = springOps.get(0);
				boolean scenarioShouldFail = expectedFailureKind(scenario) != null;
				c5Pass = !watchdogTimedOut && (scenarioShouldFail ? op.hasError() : (isSuccess && !op.hasError()));
			}
			c6Pass = !watchdogTimedOut && springOps.size() == serverAttempts;
		}

		return new CellRunOutcome(
				setup.setupId(), mode, scenario, rep, outcome, snippet, errorClass, observedGuardKind,
				serverAttempts, minGapMs, maxGapMs, elapsedMs, watchdogTimedOut,
				c1Applies, c1Pass,
				c2Applies, c2Pass,
				c3Applies, c3Pass,
				c4Applies, c4Pass,
				c5Applies, c5Pass,
				c6Applies, c6Pass);
	}

	private static FailureKind expectedFailureKind(Scenario scenario) {
		return switch (scenario) {
			case S03_PERSISTENT_503 -> FailureKind.SERVER_ERROR;
			case S05_PERSISTENT_429 -> FailureKind.RATE_LIMITED;
			case S06_CLIENT_ERROR_400 -> FailureKind.CLIENT_ERROR;
			case S07_AUTH_ERROR_401 -> FailureKind.AUTHENTICATION;
			case S09_HTTP_200_NON_JSON -> FailureKind.MALFORMED_RESPONSE;
			case S10_HTTP_200_EMPTY_CONTENT -> FailureKind.EMPTY_RESPONSE;
			case S11_STREAM_TRUNCATED -> FailureKind.TRUNCATED_STREAM;
			case S12_STREAM_ERROR_EVENT -> FailureKind.STREAM_ERROR_EVENT;
			case S14_PERMANENT_HANG, S15_SLOW_FIRST_TOKEN -> FailureKind.NO_RESPONSE;
			default -> null;
		};
	}

	private void writeContractMatrixCsv(List<CellRunOutcome> runs) throws IOException {
		Path path = RESULTS_DIR.resolve("contract_matrix.csv");
		try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			w.write("setup,mode,scenario,rep,outcome,server_attempts,min_gap_ms,max_gap_ms,elapsed_ms,watchdog_timeout,error_class,guard_kind,c1,c2,c3,c4,c5,c6\n");
			for (CellRunOutcome r : runs) {
				w.write(String.format(Locale.US,
						"%s,%s,%s,%d,%s,%d,%.2f,%.2f,%.2f,%s,%s,%s,%s,%s,%s,%s,%s,%s%n",
						r.setup(), r.mode(), r.scenario().name(), r.repetition(), r.outcome(),
						r.serverAttempts(), r.minGapMs(), r.maxGapMs(), r.elapsedMs(),
						r.watchdogTimedOut(), csvSafe(r.errorClass()), csvSafe(r.observedGuardKind()),
						flag(r.c1Applies(), r.c1Pass()),
						flag(r.c2Applies(), r.c2Pass()),
						flag(r.c3Applies(), r.c3Pass()),
						flag(r.c4Applies(), r.c4Pass()),
						flag(r.c5Applies(), r.c5Pass()),
						flag(r.c6Applies(), r.c6Pass())));
			}
		}
	}

	private void writeContractSummaryCsv(List<CellRunOutcome> runs) throws IOException {
		// Group by (setup, mode, scenario) -> all reps must pass for a cell to pass (matching Paper A Eq. 4)
		Map<String, List<CellRunOutcome>> byCell = new LinkedHashMap<>();
		for (CellRunOutcome r : runs) {
			String key = r.setup() + "|" + r.mode() + "|" + r.scenario().name();
			byCell.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
		}

		List<String> setupOrder = List.of("spring_ai_defaults", "spring_ai_explicit", "spring_ai_guard", "plain_guard");
		List<String> clauses = List.of("C1", "C2", "C3", "C4", "C5", "C6", "ALL");
		Map<String, int[]> counts = new LinkedHashMap<>();
		for (String setup : setupOrder) {
			for (String clause : clauses) {
				counts.put(setup + "|" + clause, new int[2]); // [pass, total]
			}
		}

		for (List<CellRunOutcome> cellReps : byCell.values()) {
			CellRunOutcome first = cellReps.get(0);
			String setup = first.setup();
			if (first.c1Applies()) {
				recordCell(counts, setup, "C1", cellReps.stream().allMatch(CellRunOutcome::c1Pass));
			}
			if (first.c2Applies()) {
				recordCell(counts, setup, "C2", cellReps.stream().allMatch(CellRunOutcome::c2Pass));
			}
			if (first.c3Applies()) {
				recordCell(counts, setup, "C3", cellReps.stream().allMatch(CellRunOutcome::c3Pass));
			}
			if (first.c4Applies()) {
				recordCell(counts, setup, "C4", cellReps.stream().allMatch(CellRunOutcome::c4Pass));
			}
			if (first.c5Applies()) {
				recordCell(counts, setup, "C5", cellReps.stream().allMatch(CellRunOutcome::c5Pass));
			}
			if (first.c6Applies()) {
				recordCell(counts, setup, "C6", cellReps.stream().allMatch(CellRunOutcome::c6Pass));
			}
		}

		Path path = RESULTS_DIR.resolve("contract_summary.csv");
		try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			w.write("setup,clause,passed_cells,applicable_cells,compliance_pct\n");
			for (String setup : setupOrder) {
				for (String clause : clauses) {
					int[] pt = counts.get(setup + "|" + clause);
					double pct = pt[1] == 0 ? 0.0 : (100.0 * pt[0]) / pt[1];
					w.write(String.format(Locale.US, "%s,%s,%d,%d,%.2f%n", setup, clause, pt[0], pt[1], pct));
				}
			}
		}
	}

	private static void recordCell(Map<String, int[]> counts, String setup, String clause, boolean pass) {
		int[] c = counts.get(setup + "|" + clause);
		c[1]++;
		if (pass) {
			c[0]++;
		}
		int[] all = counts.get(setup + "|ALL");
		all[1]++;
		if (pass) {
			all[0]++;
		}
	}

	private void writeS15SensitivityCsv(List<CellRunOutcome> runs) throws IOException {
		Path path = RESULTS_DIR.resolve("s15_sensitivity.csv");
		try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			w.write("setup,tau1_seconds,outcome,server_attempts,elapsed_ms,c4_pass,c5_pass,c6_pass\n");
			for (CellRunOutcome r : runs) {
				w.write(String.format(Locale.US, "%s,8,%s,%d,%.2f,%s,%s,%s%n",
						r.setup(), r.outcome(), r.serverAttempts(), r.elapsedMs(),
						r.c4Pass(), r.c5Pass(), r.c6Pass()));
			}
		}
	}

	// =========================================================================
	// EXPERIMENT B: END-TO-END AI FILM RECOMMENDER RESILIENCE
	// =========================================================================

	private void runExperimentB_FilmRecommenderE2E(ScriptedOllamaProvider provider) throws IOException {
		MovieCatalogSeeder seeder = new MovieCatalogSeeder(movieRepository);
		seeder.run();
		long mysteryMovieId = movieRepository.findByGenreIgnoreCaseOrderByTitleAsc("Mystery").get(0).getId();
		provider.setCuratedMovieId(mysteryMovieId);

		List<Scenario> e2eScenarios = List.of(
				Scenario.S01_HAPPY_PATH,
				Scenario.S02_TRANSIENT_500_THEN_200,
				Scenario.S03_PERSISTENT_503,
				Scenario.S04_RATE_LIMIT_429_THEN_200,
				Scenario.S06_CLIENT_ERROR_400,
				Scenario.S08_TRANSIENT_SILENCE_THEN_200,
				Scenario.S09_HTTP_200_NON_JSON,
				Scenario.S10_HTTP_200_EMPTY_CONTENT,
				Scenario.S14_PERMANENT_HANG
		);

		Path path = RESULTS_DIR.resolve("app_e2e_resilience.csv");
		try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			w.write("variant,app_mode,scenario,status,db_rows_added,server_attempts,elapsed_ms,telemetry_errors,telemetry_kind\n");

			for (String variant : List.of("unhardened_explicit", "guarded")) {
				for (String appMode : List.of("curated_catalog", "ai_global_discovery")) {
					GuardTelemetryRecorder recorder = new GuardTelemetryRecorder();
					ObservationRegistry registry = ObservationRegistry.create();
					registry.observationConfig().observationHandler(recorder);

					OllamaChatModel chatModel = buildAppChatModel(provider.getBaseUrl(), "guarded".equals(variant), registry);
					ChatClient.Builder clientBuilder = ChatClient.builder(chatModel);

					MovieRecommendationService recService = new MovieRecommendationService(
							movieRepository, recommendationRequestRepository,
							new SpringAiMovieSelectionClient(clientBuilder));
					MovieDiscoveryService discService = new MovieDiscoveryService(
							movieRepository, discoveryRequestRepository, discoverySuggestionRepository,
							new SpringAiMovieDiscoveryClient(clientBuilder), "llama3.2:1b");

					for (Scenario scenario : e2eScenarios) {
						provider.setTimings(scenario == Scenario.S14_PERMANENT_HANG ? 12_000L : 5_000L, 5_500L, 1_500L, 2);
						PayloadProfile profile = "curated_catalog".equals(appMode)
								? PayloadProfile.CURATED_FILM_SELECTION
								: PayloadProfile.GLOBAL_FILM_DISCOVERY;
						provider.reset(scenario, profile);
						recorder.clear();

						long recBefore = recommendationRequestRepository.count();
						long discBefore = discoveryRequestRepository.count();
						long startNanos = System.nanoTime();
						String status;
						if ("curated_catalog".equals(appMode)) {
							RecommendationOutcome out = recService.recommend(
									new RecommendationForm("Mystery", "A clever investigation with twists"));
							status = out.status().name();
						}
						else {
							DiscoveryOutcome out = discService.discover(
									new RecommendationForm("Science Fiction", "a man stuck left alone in mars"));
							status = out.status().name();
						}
						double elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0;
						long dbRowsAdded = "curated_catalog".equals(appMode)
								? (recommendationRequestRepository.count() - recBefore)
								: (discoveryRequestRepository.count() - discBefore);

						List<RecordedObservation> callObs = recorder.snapshotByName(
								"guarded".equals(variant) ? GuardObservations.CALL_OBSERVATION_NAME : "gen_ai.client.operation");
						long errObs = callObs.stream().filter(RecordedObservation::hasError).count();
						String kind = callObs.isEmpty() ? "" : callObs.get(0).errorType();

						w.write(String.format(Locale.US, "%s,%s,%s,%s,%d,%d,%.2f,%d,%s%n",
								variant, appMode, scenario.name(), status, dbRowsAdded,
								provider.getAttemptCount(), elapsedMs, errObs, csvSafe(kind)));
					}
				}
			}
		}
	}

	private OllamaChatModel buildAppChatModel(String baseUrl, boolean guarded, ObservationRegistry registry) {
		if (guarded) {
			GuardPolicy policy = GuardPolicy.benchmark();
			OllamaApi api = OllamaApi.builder()
					.baseUrl(baseUrl)
					.restClientBuilder(RestClient.builder()
							.requestFactory(new GuardedClientHttpRequestFactory(policy, registry)))
					.webClientBuilder(WebClient.builder()
							.clientConnector(new GuardedClientHttpConnector(policy, registry)))
					.responseErrorHandler(RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER)
					.build();
			return OllamaChatModel.builder()
					.ollamaApi(api)
					.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.2).numPredict(512).build())
					.observationRegistry(registry)
					.retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
					.build();
		}

		HttpClient jdkClient = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.connectTimeout(Duration.ofSeconds(3))
				.build();
		JdkClientHttpRequestFactory syncFactory = new JdkClientHttpRequestFactory(jdkClient);
		syncFactory.setReadTimeout(Duration.ofSeconds(3));
		OllamaApi api = OllamaApi.builder()
				.baseUrl(baseUrl)
				.restClientBuilder(RestClient.builder().requestFactory(syncFactory))
				.responseErrorHandler(RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER)
				.build();
		RetryTemplate explicit = new RetryTemplate(RetryPolicy.builder()
				.maxRetries(2)
				.includes(TransientAiException.class, ResourceAccessException.class)
				.delay(Duration.ofMillis(500))
				.multiplier(2.0)
				.build());
		return OllamaChatModel.builder()
				.ollamaApi(api)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.2).numPredict(512).build())
				.observationRegistry(registry)
				.retryTemplate(explicit)
				.build();
	}

	// =========================================================================
	// EXPERIMENT C: LIVE LOCAL OLLAMA (llama3.2:1b) VALIDATION
	// =========================================================================

	private void runExperimentC_LiveLocalOllama() throws Exception {
		String ollamaBase = "http://127.0.0.1:11434";
		HttpClient probe = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
		try {
			HttpResponse<String> tags = probe.send(
					HttpRequest.newBuilder(URI.create(ollamaBase + "/api/tags")).timeout(Duration.ofSeconds(3)).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			assertThat(tags.statusCode()).isEqualTo(200);
			assertThat(tags.body()).contains("llama3.2:1b");
		}
		catch (Exception ex) {
			throw new IllegalStateException("Local Ollama server with llama3.2:1b must be running on 127.0.0.1:11434", ex);
		}

		GuardTelemetryRecorder recorder = new GuardTelemetryRecorder();
		ObservationRegistry registry = ObservationRegistry.create();
		registry.observationConfig().observationHandler(recorder);

		OllamaApi nativeApi = OllamaApi.builder().baseUrl(ollamaBase).build();
		OllamaChatModel nativeModel = OllamaChatModel.builder()
				.ollamaApi(nativeApi)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).numPredict(16).build())
				.observationRegistry(registry)
				.build();

		GuardPolicy prodPolicy = GuardPolicy.defaults();
		OllamaApi guardedApi = OllamaApi.builder()
				.baseUrl(ollamaBase)
				.restClientBuilder(RestClient.builder()
						.requestFactory(new GuardedClientHttpRequestFactory(prodPolicy, registry)))
				.webClientBuilder(WebClient.builder()
						.clientConnector(new GuardedClientHttpConnector(prodPolicy, registry)))
				.build();
		OllamaChatModel guardedModel = OllamaChatModel.builder()
				.ollamaApi(guardedApi)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).numPredict(16).build())
				.observationRegistry(registry)
				.retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
				.build();
		PlainJdkOllamaGuardClient plainGuard = new PlainJdkOllamaGuardClient(prodPolicy, registry);

		// Warm-up 2 calls so model weights stay hot in RAM/VRAM
		nativeModel.call(new Prompt("Reply with OK."));
		guardedModel.call(new Prompt("Reply with OK."));

		int callsPerCell = 50;
		List<String> summaryRows = new ArrayList<>();
		summaryRows.add("client,mode,model,calls,successes,false_rejections,median_ms,p95_ms");

		summaryRows.add(measureLiveOllamaCell("Spring AI native", "sync", callsPerCell,
				() -> nativeModel.call(new Prompt("Name one genre of cinema in 2 words.")).getResult().getOutput().getText()));
		summaryRows.add(measureLiveOllamaCell("Spring AI + guard", "sync", callsPerCell,
				() -> guardedModel.call(new Prompt("Name one genre of cinema in 2 words.")).getResult().getOutput().getText()));
		summaryRows.add(measureLiveOllamaCell("Spring AI native", "stream", callsPerCell,
				() -> String.join("", nativeModel.stream(new Prompt("Name one genre of cinema in 2 words."))
						.map(r -> r.getResult() != null && r.getResult().getOutput() != null && r.getResult().getOutput().getText() != null
								? r.getResult().getOutput().getText() : "")
						.collectList().block())));
		summaryRows.add(measureLiveOllamaCell("Spring AI + guard", "stream", callsPerCell,
				() -> String.join("", guardedModel.stream(new Prompt("Name one genre of cinema in 2 words."))
						.map(r -> r.getResult() != null && r.getResult().getOutput() != null && r.getResult().getOutput().getText() != null
								? r.getResult().getOutput().getText() : "")
						.collectList().block())));
		summaryRows.add(measureLiveOllamaCell("plain + guard", "sync", callsPerCell,
				() -> plainGuard.chatSync(URI.create(ollamaBase + "/api/chat"),
						"{\"model\":\"llama3.2:1b\",\"stream\":false,\"options\":{\"temperature\":0,\"num_predict\":16},\"messages\":[{\"role\":\"user\",\"content\":\"Name one genre of cinema in 2 words.\"}]}")));
		summaryRows.add(measureLiveOllamaCell("plain + guard", "stream", callsPerCell,
				() -> String.join("", plainGuard.chatStream(URI.create(ollamaBase + "/api/chat"),
						"{\"model\":\"llama3.2:1b\",\"stream\":true,\"options\":{\"temperature\":0,\"num_predict\":16},\"messages\":[{\"role\":\"user\",\"content\":\"Name one genre of cinema in 2 words.\"}]}"))));

		Files.write(RESULTS_DIR.resolve("real_ollama_results.csv"), summaryRows, StandardCharsets.UTF_8);

		// Also run 10 live AI Film Recommender end-to-end prompts (5 Curated + 5 Global Discovery) with Guard enabled
		MovieCatalogSeeder seeder = new MovieCatalogSeeder(movieRepository);
		seeder.run();
		OllamaChatModel appGuardedModel = OllamaChatModel.builder()
				.ollamaApi(guardedApi)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.2).numPredict(1024).build())
				.observationRegistry(registry)
				.retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
				.build();
		ChatClient.Builder appBuilder = ChatClient.builder(appGuardedModel);
		MovieRecommendationService recService = new MovieRecommendationService(
				movieRepository, recommendationRequestRepository, new SpringAiMovieSelectionClient(appBuilder));
		MovieDiscoveryService discService = new MovieDiscoveryService(
				movieRepository, discoveryRequestRepository, discoverySuggestionRepository,
				new SpringAiMovieDiscoveryClient(appBuilder), "llama3.2:1b");

		List<String> appLiveRows = new ArrayList<>();
		appLiveRows.add("app_mode,genre,prompt,status,result_count,elapsed_ms");
		List<RecommendationForm> curatedPrompts = List.of(
				new RecommendationForm("Mystery", "A clever investigation with surprising twists"),
				new RecommendationForm("Science Fiction", "Space survival and lonely astronaut"),
				new RecommendationForm("Animation", "Heartwarming family adventure with music"),
				new RecommendationForm("Drama", "Inspiring story about perseverance"),
				new RecommendationForm("Action", "Fast-paced tactical mission")
		);
		for (RecommendationForm f : curatedPrompts) {
			long t0 = System.nanoTime();
			RecommendationOutcome out = recService.recommend(f);
			double ms = (System.nanoTime() - t0) / 1_000_000.0;
			appLiveRows.add(String.format(Locale.US, "curated_catalog,%s,\"%s\",%s,%d,%.2f",
					f.genre(), f.preferences(), out.status().name(), out.recommendations().size(), ms));
		}

		List<RecommendationForm> discoveryPrompts = List.of(
				new RecommendationForm("Animation", "son of viking be friend with a dragon"),
				new RecommendationForm("Science Fiction", "a man stuck left alone in mars"),
				new RecommendationForm("Mystery", "wealthy novelist murdered and detective investigates family"),
				new RecommendationForm("Adventure", "young wizard attends magic school"),
				new RecommendationForm("Action", "retired hitman seeks vengeance for his dog")
		);
		for (RecommendationForm f : discoveryPrompts) {
			long t0 = System.nanoTime();
			DiscoveryOutcome out = discService.discover(f);
			double ms = (System.nanoTime() - t0) / 1_000_000.0;
			appLiveRows.add(String.format(Locale.US, "ai_global_discovery,%s,\"%s\",%s,%d,%.2f",
					f.genre(), f.preferences(), out.status().name(), out.films().size(), ms));
		}
		Files.write(RESULTS_DIR.resolve("real_ollama_app_prompts.csv"), appLiveRows, StandardCharsets.UTF_8);
	}

	private String measureLiveOllamaCell(String client, String mode, int count, Callable<String> call) {
		double[] latenciesMs = new double[count];
		int successes = 0;
		for (int i = 0; i < count; i++) {
			long t0 = System.nanoTime();
			try {
				String res = call.call();
				latenciesMs[i] = (System.nanoTime() - t0) / 1_000_000.0;
				if (res != null && !res.isBlank()) {
					successes++;
				}
			}
			catch (Exception ex) {
				latenciesMs[i] = (System.nanoTime() - t0) / 1_000_000.0;
			}
		}
		Arrays.sort(latenciesMs);
		double median = percentile(latenciesMs, 50.0);
		double p95 = percentile(latenciesMs, 95.0);
		int falseRejections = count - successes;
		return String.format(Locale.US, "%s,%s,llama3.2:1b,%d,%d,%d,%.2f,%.2f",
				client, mode, count, successes, falseRejections, median, p95);
	}

	// =========================================================================
	// EXPERIMENT D: MICROSECOND OVERHEAD BENCHMARK
	// =========================================================================

	private void runExperimentD_MicrosecondOverhead(ScriptedOllamaProvider provider) throws Exception {
		provider.reset(Scenario.S01_HAPPY_PATH, PayloadProfile.BENCHMARK_TEXT);
		String baseUrl = provider.getBaseUrl();
		URI chatUri = URI.create(baseUrl + "/api/chat");

		GuardPolicy policy = GuardPolicy.benchmark();
		ObservationRegistry noop = ObservationRegistry.NOOP;
		HttpClient sharedHttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

		OllamaApi nativeSpringApi = OllamaApi.builder()
				.baseUrl(baseUrl)
				.restClientBuilder(RestClient.builder().requestFactory(new JdkClientHttpRequestFactory(sharedHttpClient)))
				.webClientBuilder(WebClient.builder().clientConnector(new JdkClientHttpConnector(sharedHttpClient)))
				.build();
		OllamaChatModel nativeModel = OllamaChatModel.builder()
				.ollamaApi(nativeSpringApi)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).build())
				.retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
				.build();

		OllamaApi guardedSpringApi = OllamaApi.builder()
				.baseUrl(baseUrl)
				.restClientBuilder(RestClient.builder().requestFactory(
						new GuardedClientHttpRequestFactory(sharedHttpClient, policy, noop)))
				.webClientBuilder(WebClient.builder().clientConnector(
						new GuardedClientHttpConnector(sharedHttpClient, policy, noop)))
				.build();
		OllamaChatModel guardedModel = OllamaChatModel.builder()
				.ollamaApi(guardedSpringApi)
				.options(OllamaChatOptions.builder().model("llama3.2:1b").temperature(0.0).build())
				.retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
				.build();

		PlainJdkOllamaGuardClient plainGuard = new PlainJdkOllamaGuardClient(sharedHttpClient, policy, noop);
		String syncJson = "{\"model\":\"llama3.2:1b\",\"stream\":false,\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}";
		String streamJson = "{\"model\":\"llama3.2:1b\",\"stream\":true,\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}";

		List<String> rows = new ArrayList<>();
		rows.add("client,mode,calls_per_variant,median_without_us,median_with_us,added_median_us,p95_without_us,p95_with_us,added_p95_us");

		rows.add(measureOverheadPair("Spring AI", "sync", 300, 1000,
				() -> nativeModel.call(new Prompt("hi")).getResult().getOutput().getText(),
				() -> guardedModel.call(new Prompt("hi")).getResult().getOutput().getText()));

		rows.add(measureOverheadPair("Spring AI", "stream", 300, 1000,
				() -> nativeModel.stream(new Prompt("hi")).collectList().block(),
				() -> guardedModel.stream(new Prompt("hi")).collectList().block()));

		rows.add(measureOverheadPair("java.net.http", "sync", 300, 1000,
				() -> sharedHttpClient.send(
						HttpRequest.newBuilder(chatUri)
								.header("Content-Type", "application/json")
								.POST(HttpRequest.BodyPublishers.ofString(syncJson))
								.build(),
						HttpResponse.BodyHandlers.ofString()).body(),
				() -> plainGuard.chatSync(chatUri, syncJson)));

		rows.add(measureOverheadPair("java.net.http", "stream", 300, 1000,
				() -> {
					var resp = sharedHttpClient.send(
							HttpRequest.newBuilder(chatUri)
									.header("Content-Type", "application/json")
									.POST(HttpRequest.BodyPublishers.ofString(streamJson))
									.build(),
							HttpResponse.BodyHandlers.ofLines());
					return resp.body().toList();
				},
				() -> plainGuard.chatStream(chatUri, streamJson)));

		Files.write(RESULTS_DIR.resolve("overhead_results.csv"), rows, StandardCharsets.UTF_8);
	}

	private String measureOverheadPair(
			String client,
			String mode,
			int warmup,
			int measuredCalls,
			Callable<?> withoutGuard,
			Callable<?> withGuard) throws Exception {

		for (int i = 0; i < warmup; i++) {
			withoutGuard.call();
			withGuard.call();
		}

		double[] withoutUs = new double[measuredCalls];
		double[] withUs = new double[measuredCalls];
		int block = 50;
		int idxWithout = 0;
		int idxWith = 0;

		while (idxWithout < measuredCalls || idxWith < measuredCalls) {
			for (int b = 0; b < block && idxWithout < measuredCalls; b++) {
				long t0 = System.nanoTime();
				withoutGuard.call();
				withoutUs[idxWithout++] = (System.nanoTime() - t0) / 1_000.0;
			}
			for (int b = 0; b < block && idxWith < measuredCalls; b++) {
				long t0 = System.nanoTime();
				withGuard.call();
				withUs[idxWith++] = (System.nanoTime() - t0) / 1_000.0;
			}
		}

		Arrays.sort(withoutUs);
		Arrays.sort(withUs);
		double medWithout = percentile(withoutUs, 50.0);
		double medWith = percentile(withUs, 50.0);
		double p95Without = percentile(withoutUs, 95.0);
		double p95With = percentile(withUs, 95.0);
		double addedMed = medWith - medWithout;
		double addedP95 = p95With - p95Without;

		return String.format(Locale.US, "%s,%s,%d,%.1f,%.1f,%.1f,%.1f,%.1f,%.1f",
				client, mode, measuredCalls, medWithout, medWith, addedMed, p95Without, p95With, addedP95);
	}

	private void writeEnvironmentInfo() throws IOException {
		Path guardDir = Paths.get("src", "main", "java", "com", "awannada", "filmrecommender", "guard");
		long coreLoc = countNonCommentLines(guardDir, List.of(
				"FailureKind.java", "GuardException.java", "GuardPolicy.java", "RetryRules.java",
				"OllamaWireCheck.java", "GuardedNdjsonStream.java", "GuardObservations.java",
				"GuardTelemetryRecorder.java", "GuardSyncExecutor.java", "GuardStreamExecutor.java"));
		long adapterSyncLoc = countNonCommentLines(guardDir, List.of("GuardedClientHttpRequestFactory.java"));
		long adapterStreamLoc = countNonCommentLines(guardDir, List.of("GuardedClientHttpConnector.java"));
		long plainLoc = countNonCommentLines(guardDir, List.of("PlainJdkOllamaGuardClient.java"));
		long springConfigLoc = countNonCommentLines(guardDir, List.of("LlmGuardProperties.java", "LlmGuardConfiguration.java"));

		String json = String.format(Locale.US, """
				{
				  "timestamp": "%s",
				  "os_name": "%s",
				  "os_version": "%s",
				  "os_arch": "%s",
				  "java_version": "%s",
				  "spring_boot_version": "4.1.0",
				  "spring_ai_version": "2.0.0",
				  "ollama_model": "llama3.2:1b",
				  "available_processors": %d,
				  "loc_guard_core": %d,
				  "loc_spring_sync_adapter": %d,
				  "loc_spring_stream_adapter": %d,
				  "loc_plain_jdk_client": %d,
				  "loc_spring_config": %d
				}
				""",
				Instant.now().toString(),
				csvSafe(System.getProperty("os.name")),
				csvSafe(System.getProperty("os.version")),
				csvSafe(System.getProperty("os.arch")),
				csvSafe(System.getProperty("java.version")),
				Runtime.getRuntime().availableProcessors(),
				coreLoc, adapterSyncLoc, adapterStreamLoc, plainLoc, springConfigLoc);

		Files.writeString(RESULTS_DIR.resolve("environment_info.json"), json, StandardCharsets.UTF_8);
	}

	private static long countNonCommentLines(Path dir, List<String> files) throws IOException {
		long total = 0;
		for (String f : files) {
			Path p = dir.resolve(f);
			if (!Files.exists(p)) {
				continue;
			}
			boolean inBlockComment = false;
			for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
				String t = line.trim();
				if (t.isEmpty()) {
					continue;
				}
				if (inBlockComment) {
					if (t.contains("*/")) {
						inBlockComment = false;
					}
					continue;
				}
				if (t.startsWith("/*")) {
					if (!t.contains("*/")) {
						inBlockComment = true;
					}
					continue;
				}
				if (t.startsWith("//") || t.startsWith("*")) {
					continue;
				}
				total++;
			}
		}
		return total;
	}

	private static double percentile(double[] sorted, double p) {
		if (sorted.length == 0) {
			return 0.0;
		}
		double rank = (p / 100.0) * (sorted.length - 1);
		int lo = (int) Math.floor(rank);
		int hi = (int) Math.ceil(rank);
		if (lo == hi) {
			return sorted[lo];
		}
		return sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo);
	}

	private static String flag(boolean applies, boolean pass) {
		if (!applies) {
			return "NA";
		}
		return pass ? "1" : "0";
	}

	private static String csvSafe(String s) {
		return s == null ? "" : s.replace(",", ";").replace("\n", " ").replace("\r", " ");
	}
}
