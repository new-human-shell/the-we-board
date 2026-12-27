package org.weboard.ime.data;

import org.weboard.core.Candidate;

import java.io.BufferedReader;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Uses the production model, shipped assets and its non-Android asset-loading entry point. */
public final class Benchmark {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path assets = Path.of(args[0]);
        TypingModel model = new TypingModel(name -> Files.newInputStream(assets.resolve(name)));
        model.warmUp("en-US");
        Method withContext = null;
        try {
            withContext = TypingModel.class.getMethod("suggest", String.class, String.class,
                    String.class, String.class);
        } catch (NoSuchMethodException oldModel) {
            // The previous release accepts only one preceding word.
        }
        try (BufferedReader cases = Files.newBufferedReader(Path.of(args[1]));
             PrintWriter output = new PrintWriter(Files.newBufferedWriter(Path.of(args[2]), StandardCharsets.UTF_8))) {
            String line;
            while ((line = cases.readLine()) != null) {
                String[] item = line.split("\\t", -1);
                String query = item[4], expected = item[5];
                long start = System.nanoTime();
                List<Candidate> candidates = withContext == null ? model.suggest("en-US", query, item[3])
                        : (List<Candidate>) withContext.invoke(model, "en-US", query, item[2], item[3]);
                long nanos = System.nanoTime() - start;
                String automatic = "";
                int rank = 0;
                for (int i = 0; i < candidates.size(); i++) {
                    Candidate c = candidates.get(i);
                    if (c.exact) automatic = c.output;
                    if (rank == 0 && c.output.equalsIgnoreCase(expected)) rank = i + 1;
                }
                String top = String.join("|", candidates.stream().limit(5).map(c -> c.output).toList());
                output.println(line + "\t" + rank + "\t" + automatic + "\t" + nanos + "\t" + top);
            }
            if (output.checkError()) throw new java.io.IOException("Cannot write benchmark results");
        }
    }
}
