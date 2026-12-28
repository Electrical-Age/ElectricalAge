package mods.eln.cad;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The game loads the models assets/eln/model/index.txt names, and no others: one left out is invisible, without a word (robot modules, 2026-12-28). */
class ModelIndexTest {
    @Test
    void namesEveryModel() throws Exception {
        Path root = Path.of(ModelIndexTest.class.getResource("/assets/eln/model/index.txt").toURI()).getParent();
        TreeSet<String> there;
        try (var files = Files.walk(root)) {
            there = files.map(p -> root.relativize(p).toString().replace('\\', '/')).filter(p -> p.toLowerCase().endsWith(".obj")).collect(Collectors.toCollection(TreeSet::new));
        }
        List<String> named = Files.readAllLines(root.resolve("index.txt")).stream().filter(s -> !s.isBlank()).toList();
        assertEquals(String.join("\n", there), String.join("\n", new TreeSet<>(named)), "run script/gen_model_index.py");
    }
}
