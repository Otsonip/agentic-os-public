package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Classify the free models: measure, write {@code data/model-quality.json}, print a table.
 *
 * <p>Run it without a server:
 *
 * <pre>
 * java -jar app.jar --spring.main.web-application-type=none \
 *      --agentic.probe-models=run --agentic.api-key=...
 * </pre>
 *
 * After that, {@link ModelCatalog#freeToolModels()} only offers models that were measured to call
 * tools, and {@link ModelCatalog#proseModels()} puts the good writers first.
 */
@Component
public class ModelProbeRunner implements ApplicationRunner {

    private final ModelCatalog catalog;
    private final ConfigurableApplicationContext context;
    private final String mode;
    private final String apiKey;
    private final String baseUrl;
    private final int trials;

    public ModelProbeRunner(ModelCatalog catalog, ConfigurableApplicationContext context,
                            @Value("${agentic.probe-models:}") String mode,
                            @Value("${agentic.api-key:}") String apiKey,
                            @Value("${agentic.base-url:https://openrouter.ai/api/v1}") String baseUrl,
                            @Value("${agentic.probe-trials:2}") int trials) {
        this.catalog = catalog;
        this.context = context;
        this.mode = mode == null ? "" : mode.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl;
        this.trials = Math.max(1, Math.min(5, trials));
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (mode.isBlank()) {
            return;   // the normal server path: nothing to do
        }
        List<String> models = new ArrayList<>();
        if (mode.startsWith("run:")) {
            for (String id : mode.substring(4).split(",")) {
                if (!id.isBlank()) {
                    models.add(id.trim());
                }
            }
        } else {
            for (ModelCatalog.Model m : catalog.candidates()) {
                models.add(m.id());
            }
        }
        if (models.isEmpty()) {
            System.out.println("probe: no models to probe");
            return;
        }
        if (apiKey.isBlank()) {
            System.out.println("probe: --agentic.api-key is required");
            return;
        }

        ObjectMapper mapper = new ObjectMapper();
        ModelProbe probe = new ModelProbe(model ->
                new OpenAiCompatibleLlmClient(mapper, baseUrl, apiKey, model));

        System.out.printf(Locale.ROOT, "probing %d models × %d trials (alive → tools → args → stream)%n",
                models.size(), trials);
        long started = System.currentTimeMillis();

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, models.size()));
        List<Future<ModelProbe.Result>> futures = new ArrayList<>();
        for (String model : models) {
            futures.add(pool.submit(() -> {
                List<ModelProbe.Result> each = new ArrayList<>();
                for (int i = 0; i < trials; i++) {
                    each.add(probe.probe(model));
                }
                ModelProbe.Result r = ModelProbe.merge(each);
                System.out.printf(Locale.ROOT, "  %-46s %-10s %5d ms  %s%n",
                        r.model(), r.verdict(), r.latencyMs(), String.join("; ", r.notes()));
                return r;
            }));
        }
        List<ModelProbe.Result> results = new ArrayList<>();
        for (Future<ModelProbe.Result> f : futures) {
            try {
                results.add(f.get());
            } catch (Exception e) {
                System.out.println("  probe failed: " + e.getMessage());
            }
        }
        pool.shutdown();

        results.sort(Comparator.comparing((ModelProbe.Result r) -> r.verdict().ordinal())
                .thenComparingLong(ModelProbe.Result::latencyMs));
        ModelQuality.write(catalog.qualityFile(), results);

        System.out.println();
        System.out.printf(Locale.ROOT, "%-12s %3d%n", "TOOL_READY", count(results, ModelProbe.Verdict.TOOL_READY));
        System.out.printf(Locale.ROOT, "%-12s %3d%n", "TEXT_ONLY", count(results, ModelProbe.Verdict.TEXT_ONLY));
        System.out.printf(Locale.ROOT, "%-12s %3d%n", "FLAKY", count(results, ModelProbe.Verdict.FLAKY));
        System.out.printf(Locale.ROOT, "%-12s %3d%n", "DEAD", count(results, ModelProbe.Verdict.DEAD));
        System.out.printf(Locale.ROOT, "written to %s in %d s%n",
                catalog.qualityFile(), (System.currentTimeMillis() - started) / 1000);
        // A probe run is a command, not a server: exit when the work is done, or the shell waits for
        // threads that will never finish and the run looks hung after its own success message.
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    private static long count(List<ModelProbe.Result> results, ModelProbe.Verdict v) {
        return results.stream().filter(r -> r.verdict() == v).count();
    }
}
