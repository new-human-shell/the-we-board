import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.weboard.core.Candidate;
import org.weboard.core.CandidateEngine;
import org.weboard.core.DictionaryParser;
import org.weboard.core.ParseResult;
import org.weboard.core.SuggestionLanguages;

/** Host JDK microbenchmark of lookup only. Excludes parsing, indexing and rendering. */
public class Lookup {
    private static final ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static volatile List<Candidate> result;

    public static void main(String[] args) throws Exception {
        ParseResult dictionary = DictionaryParser.parse(Files.readString(Path.of(args[0])));
        if (dictionary.hasErrors()) throw new IllegalArgumentException("invalid dictionary");
        CandidateEngine engine = new CandidateEngine(dictionary.entries);
        Map<String, Integer> usage = new HashMap<>();
        for (int i = 0; i < dictionary.entries.size(); i += 80) {
            usage.put(dictionary.entries.get(i).identity(), i % 9 + 1);
        }
        System.out.printf("%d entries, %d learned%n", dictionary.entries.size(), usage.size());
        for (String query : List.of("s", "sh", "shi", "nan", "munus", "nonmatch")) {
            for (int i = 0; i < 600; i++) lookup(engine, query, usage);
            long[] nanos = new long[1000];
            long before = bean.getCurrentThreadAllocatedBytes();
            long startCpu = bean.getCurrentThreadCpuTime();
            for (int i = 0; i < nanos.length; i++) {
                long start = System.nanoTime();
                lookup(engine, query, usage);
                nanos[i] = System.nanoTime() - start;
            }
            double cpuMicros = (bean.getCurrentThreadCpuTime() - startCpu) / 1000. / nanos.length;
            long bytes = (bean.getCurrentThreadAllocatedBytes() - before) / nanos.length;
            Arrays.sort(nanos);
            System.out.printf(Locale.ROOT, "%-9s %4d results  mean CPU %7.2f us  "
                            + "wall median %7.2f us  p95 %7.2f us  %6d B/op%n",
                    query, result.size(), cpuMicros, nanos[nanos.length / 2] / 1000.,
                    nanos[nanos.length * 95 / 100] / 1000., bytes);
        }
    }

    private static void lookup(CandidateEngine engine, String query, Map<String, Integer> usage) {
        result = engine.lookup(query, true, false, usage, SuggestionLanguages.OTHER_CUNEIFORM_READINGS);
    }
}
