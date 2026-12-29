import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One source for all versions of Minecraft. Usage: Preprocess version names.txt from to [from to ...]
 *
 * The files are written for the newest version. Where an older one differs:
 *   //#if >=1.21.5        (also <, and several parts joined with &&)
 *   code
 *   //#elseif >=1.21.2
 *   //$$ code of older versions, commented out
 *   //#else
 *   //$$ code
 *   //#endif
 * Names that only changed are listed in names.txt: "version | regular expression | replacement | files" is done below that version.
 * Other files than sources are only changed where the line names them, and lines like "- 1.21.4 | regular expression" leave files out below that version,
 * those with a "+" from that version on.
 * A file that starts with //#only and a condition is left out of all other versions.
 */
public final class Preprocess {
    private record Rename(Pattern from, String to, Pattern files) {
    }

    private static int[] version;

    public static void main(final String[] args) throws IOException {
        version = parse(args[0]);
        final List<Rename> renames = new ArrayList<>();
        final List<Pattern> absent = new ArrayList<>();
        for (final String line : Files.readAllLines(Path.of(args[1]))) {
            if (line.startsWith("- ")) {
                final String[] parts = line.substring(2).split(" \\| ", -1);
                if (compare(version, parse(parts[0].strip())) < 0) {
                    absent.add(Pattern.compile(parts[1].strip()));
                }
            } else if (line.startsWith("+ ")) {
                final String[] parts = line.substring(2).split(" \\| ", -1);
                if (compare(version, parse(parts[0].strip())) >= 0) {
                    absent.add(Pattern.compile(parts[1].strip()));
                }
            } else if (!line.isBlank() && !line.startsWith("#")) {
                final String[] parts = line.split(" \\| ", -1);
                if (compare(version, parse(parts[0].strip())) < 0) {
                    renames.add(new Rename(Pattern.compile(parts[1].strip()), parts[2].strip(), parts.length > 3 ? Pattern.compile(parts[3].strip()) : null));
                }
            }
        }
        for (int i = 2; i < args.length; i += 2) {
            final Path from = Path.of(args[i]), to = Path.of(args[i + 1]);
            final Set<Path> written = new HashSet<>();
            final List<Path> files;
            try (Stream<Path> all = Files.walk(from)) {
                files = all.filter(Files::isRegularFile).toList();
            }
            for (final Path file : files) {
                final Path target = to.resolve(from.relativize(file).toString());
                final String name = file.getFileName().toString(), path = from.relativize(file).toString().replace('\\', '/');
                if (absent.stream().anyMatch(p -> p.matcher(path).find())) {
                    continue;
                }
                final byte[] now;
                if (name.endsWith(".java") || name.endsWith(".json")) {
                    final String text = text(name, Files.readString(file), renames);
                    if (text == null) {
                        continue;
                    }
                    now = text.getBytes(StandardCharsets.UTF_8);
                } else {
                    now = Files.readAllBytes(file);
                }
                written.add(target);
                if (!Files.exists(target) || !java.util.Arrays.equals(Files.readAllBytes(target), now)) {
                    Files.createDirectories(target.getParent());
                    Files.write(target, now);
                }
            }
            if (Files.exists(to)) {
                try (Stream<Path> all = Files.walk(to)) {
                    for (final Path old : all.filter(Files::isRegularFile).filter(p -> !written.contains(p)).toList()) {
                        Files.delete(old);
                    }
                }
            }
        }
    }

    private static String text(final String name, final String source, final List<Rename> renames) {
        final String[] lines = source.replace("\r\n", "\n").split("\n", -1);
        if (lines[0].startsWith("//#only ") && !holds(lines[0].substring(8))) {
            return null;
        }
        final StringBuilder out = new StringBuilder();
        // For each open #if: whether this part is used, and whether one of its parts already was.
        final Deque<boolean[]> open = new ArrayDeque<>();
        for (final String line : lines) {
            final String bare = line.strip();
            if (bare.startsWith("//#if ")) {
                final boolean on = holds(bare.substring(6));
                open.push(new boolean[]{on, on});
            } else if (bare.startsWith("//#elseif ")) {
                final boolean[] state = open.element();
                state[0] = !state[1] && holds(bare.substring(10));
                state[1] |= state[0];
            } else if (bare.equals("//#else")) {
                final boolean[] state = open.element();
                state[0] = !state[1];
                state[1] = true;
            } else if (bare.equals("//#endif")) {
                open.pop();
            } else if (open.stream().allMatch(s -> s[0])) {
                String used = open.isEmpty() ? line : line.replaceFirst("//\\$\\$ ?", "");
                for (final Rename rename : renames) {
                    if (rename.files == null ? name.endsWith(".java") : rename.files.matcher(name).find()) {
                        used = rename.from.matcher(used).replaceAll(rename.to);
                    }
                }
                out.append(used).append('\n');
                continue;
            }
            // Keeps the line numbers.
            if (name.endsWith(".java")) {
                out.append('\n');
            }
        }
        if (!open.isEmpty()) {
            throw new IllegalStateException(name + ": #if without #endif");
        }
        return out.substring(0, out.length() - 1);
    }

    private static boolean holds(final String condition) {
        for (final String part : condition.split("&&")) {
            final String one = part.strip();
            final boolean below = one.startsWith("<");
            if (!below && !one.startsWith(">=")) {
                throw new IllegalArgumentException("Cannot read the condition " + condition);
            }
            if (compare(version, parse(one.substring(below ? 1 : 2).strip())) < 0 != below) {
                return false;
            }
        }
        return true;
    }

    private static int[] parse(final String text) {
        return Stream.of(text.split("\\.")).mapToInt(Integer::parseInt).toArray();
    }

    private static int compare(final int[] a, final int[] b) {
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            final int difference = (i < a.length ? a[i] : 0) - (i < b.length ? b[i] : 0);
            if (difference != 0) {
                return difference;
            }
        }
        return 0;
    }
}
