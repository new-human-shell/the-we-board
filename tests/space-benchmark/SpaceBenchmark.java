package org.weboard.ime.data;

import org.weboard.core.Candidate;
import java.io.*;
import java.nio.file.*;
import java.util.List;

/** Measures the model's decision once ready, at an English space in a normal text field. */
public final class SpaceBenchmark {
    public static void main(String[] args) throws Exception {
        Path assets = Path.of(args[0]);
        var model = new TypingModel(name -> Files.newInputStream(assets.resolve(name)));
        model.warmUp("en-US");
        try (var rows = Files.newBufferedReader(Path.of(args[1]));
             var output = Files.newBufferedWriter(Path.of(args[2]))) {
            for (String row; (row = rows.readLine()) != null;) {
                String[] fields = row.split("\t", -1);
                String query = fields[4];
                long started = System.nanoTime();
                List<Candidate> choices = model.suggest("en-US", query, fields[2], fields[3]);
                long duration = System.nanoTime() - started;
                Candidate first = choices.isEmpty() ? null : choices.get(0);
                boolean apply = first != null && first.word && first.exact && first.trigger.equals(query);
                String top = String.join("|", choices.stream().limit(2).map(c -> c.output).toList());
                output.write(row + "\t" + (apply ? first.output : query) + "\t" + top + "\t" + duration + "\n");
            }
        }
    }
}
