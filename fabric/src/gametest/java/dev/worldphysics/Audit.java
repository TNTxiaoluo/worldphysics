package dev.worldphysics;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

/** Test only: with -Dworldphysics.audit=true every changed class of the game is loaded at once, which shows all mixins that do not fit. */
public final class Audit implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (!Boolean.getBoolean("worldphysics.audit")) {
            return;
        }
        System.out.println("AUDIT start");
        final ClassLoader loader = Audit.class.getClassLoader();
        try (InputStream file = loader.getResourceAsStream("worldphysics.mixins.json")) {
            final var config = JsonParser.parseReader(new InputStreamReader(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (final String list : new String[]{"mixins", "client"}) {
                for (final var name : config.getAsJsonArray(list)) {
                    for (final String target : targets(loader, config.get("package").getAsString() + "." + name.getAsString())) {
                        try {
                            Class.forName(target, false, loader);
                        } catch (final Throwable e) {
                            Throwable cause = e;
                            while (cause.getCause() != null) {
                                cause = cause.getCause();
                            }
                            System.out.println("AUDIT problem " + name.getAsString() + " in " + target + ": " + String.valueOf(cause).replace('\n', ' '));
                        }
                    }
                }
            }
        } catch (final java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        System.out.println("AUDIT end");
        Runtime.getRuntime().halt(0);
    }

    private static List<String> targets(final ClassLoader loader, final String mixin) throws java.io.IOException {
        final ClassNode node = new ClassNode();
        try (InputStream file = loader.getResourceAsStream(mixin.replace('.', '/') + ".class")) {
            new ClassReader(file).accept(node, ClassReader.SKIP_CODE);
        }
        final AnnotationNode note = node.invisibleAnnotations.stream().filter(a -> a.desc.endsWith("/Mixin;")).findFirst().orElseThrow();
        for (int i = 0; i < note.values.size(); i += 2) {
            if (note.values.get(i).equals("value")) {
                return ((List<?>) note.values.get(i + 1)).stream().map(t -> ((Type) t).getClassName()).toList();
            } else if (note.values.get(i).equals("targets")) {
                return ((List<?>) note.values.get(i + 1)).stream().flatMap(t -> Stream.of(t.toString().replace('/', '.'))).toList();
            }
        }
        return List.of();
    }
}
