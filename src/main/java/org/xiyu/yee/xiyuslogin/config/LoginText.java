package org.xiyu.yee.xiyuslogin.config;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.electronwill.nightconfig.toml.TomlParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static org.xiyu.yee.xiyuslogin.config.XiyusLoginConfig.*;

public final class LoginText {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern SLOT = Pattern.compile("\\{(\\w+)}");
    private static Map<String, Map<String, String>> languages;

    public static void load() {
        Path dir = Path.of("config/xiyuslogin/lang");
        Map<String, Map<String, String>> result = new HashMap<>();
        try {
            Files.createDirectories(dir);
            for (String id : List.of("zh_cn", "en_us")) {
                Path file = dir.resolve(id + ".json");
                var type = new TypeToken<LinkedHashMap<String, String>>() {}.getType();
                Map<String, String> values;
                try (var stream = LoginText.class.getResourceAsStream("/lang/" + id + ".json")) {
                    values = JSON.fromJson(new String(stream.readAllBytes(), StandardCharsets.UTF_8), type);
                }
                if (Files.exists(file)) {
                    Map<String, String> overrides = JSON.fromJson(Files.readString(file), type);
                    values.putAll(overrides);
                } else {
                    Path legacy = Path.of("config/xiyuslogin-language.toml");
                    if (id.equals("zh_cn") && Files.exists(legacy)) {
                        var old = new TomlParser().parse(Files.readString(legacy));
                        values.replaceAll((k, v) -> old.getOrElse(k, v));
                    }
                    Files.writeString(file, JSON.toJson(values), StandardOpenOption.CREATE_NEW);
                }
                result.put(id, Map.copyOf(values));
            }
            languages = result;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String template(String key) {
        if (languages == null) load();
        return languages.get(MODE.get() == Mode.PACK ? "en_us" : LANGUAGE.get()).get(key)
                .replace("\\n", "\n").replace('&', '§');
    }

    public static MutableComponent component(String key, Object... args) {
        if (MODE.get() != Mode.PACK) return Component.literal(text(key, args));
        var matches = SLOT.matcher(template(key));
        List<Object> values = new ArrayList<>();
        while (matches.find()) values.add(argument(matches.group(1), args));
        return Component.translatableWithFallback("xiyuslogin." + key.toLowerCase(Locale.ROOT),
                text(key, args).replace("%", "%%"), values.toArray());
    }

    private static String argument(String key, Object[] args) {
        for (int i = 0; i + 1 < args.length; i += 2)
            if (key.equals(args[i])) return String.valueOf(args[i + 1]);
        return "";
    }

    public static String text(String key, Object... args) {
        return SLOT.matcher(template(key)).replaceAll(m ->
                java.util.regex.Matcher.quoteReplacement(argument(m.group(1), args)));
    }
}
