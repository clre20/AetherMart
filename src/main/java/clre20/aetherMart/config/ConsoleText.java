package clre20.aetherMart.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 後台訊息：messages.yml 的 console.* 。
 * 伺服器上的 messages.yml 還沒載入時（例如正在讀 config.yml），改用插件內建、對應語言的預設 messages.yml，
 * 所以任何時候都不需要在程式碼裡寫死文字。變數寫法 {name}。
 */
public final class ConsoleText {

    private static volatile Messages loaded;
    private static volatile YamlConfiguration defaults = new YamlConfiguration();
    private static volatile String defaultsLanguage = "";

    private ConsoleText() {
    }

    /** onEnable 一開始呼叫：接上訊息管理器，並先讀入繁體中文的內建訊息。 */
    public static void init(JavaPlugin plugin, Messages messages) {
        loaded = messages;
        useLanguage(plugin, "zh_tw");
    }

    /** 讀到 config.yml 的 language 後呼叫：之後還沒載入 messages.yml 時改用這個語言的內建訊息。 */
    public static void useLanguage(JavaPlugin plugin, String language) {
        if (language.equals(defaultsLanguage)) {
            return;
        }
        try (InputStream in = plugin.getResource("defaults/" + language + "/messages.yml")) {
            if (in != null) {
                defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
                defaultsLanguage = language;
            }
        } catch (Exception ignored) {
            // 讀不到內建檔時只顯示鍵名
        }
    }

    /** console.* 的後台訊息。 */
    public static String t(String key, Object... vars) {
        String path = "console." + key;
        Messages m = loaded;
        String s = m == null ? null : m.raw(path);
        if (s == null || s.equals(path)) {
            s = defaults.getString(path, path);
        }
        for (int i = 0; i + 1 < vars.length; i += 2) {
            s = s.replace("{" + vars[i] + "}", String.valueOf(vars[i + 1]));
        }
        return s;
    }
}
