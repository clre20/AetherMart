package clre20.aetherMart.config;

import clre20.aetherMart.util.TimeUtil;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** shop.yml 與 auction.yml。 */
public final class MarketConfig {

    // ---- shop.yml ----
    public final Map<String, BigDecimal> shopTax = new HashMap<>();
    public final Map<String, BigDecimal> shopMinPrice = new HashMap<>();
    public int[] shopDailyReset;
    public DayOfWeek shopWeeklyDay;
    public final List<Integer> quantityButtons = new ArrayList<>();

    // ---- auction.yml ----
    public final Set<String> auctionCurrencies = new LinkedHashSet<>();
    public final Map<String, BigDecimal> auctionTax = new HashMap<>();
    public final Map<String, BigDecimal> auctionMinPrice = new HashMap<>();
    public long durationMin;
    public long durationMax;
    public long durationDefault;
    /** 上架介面時間按鈕循環的選項（已限制在 min～max，由短到長）。 */
    public final List<Long> durationPresets = new ArrayList<>();
    /** 結束前多久提醒；0 = 不提醒。 */
    public long endingSoonMs;
    public boolean newListingBroadcast;
    public long newListingCooldownMs;
    public int defaultListingLimit;
    public BigDecimal minRaisePercent;
    /** 加價快速選項（賣家設定每次加價、出價者快速加價共用）。 */
    public final List<BigDecimal> raisePresets = new ArrayList<>();
    public long knockIntervalMs;
    public int knockCount;
    public int penaltyBanDays;
    public BigDecimal penaltyFinePercent;

    /** 禁止上架的物品標籤：value 為 null 時只要有這個標籤就擋。 */
    public record TagRule(NamespacedKey key, String value) {
    }

    public final List<TagRule> bannedTags = new ArrayList<>();
    /** 一口價上架後多久才能被買；0 = 不限制。 */
    public long buyDelayMs;
    public boolean suspiciousEnabled;
    /** 低價門檻（成交價不超過這個金額才算）；沒列的幣別不檢查。 */
    public final Map<String, BigDecimal> suspiciousLowPrice = new HashMap<>();
    public long suspiciousQuickMs;
    public int suspiciousRepeatCount;

    public void load(JavaPlugin plugin) {
        YamlConfiguration s = YamlFiles.load(plugin, new File(plugin.getDataFolder(), "shop.yml"), "shop.yml", Set.of("tax", "min-price"));
        readMap(s.getConfigurationSection("tax"), shopTax, BigDecimal.ZERO, true);
        readMap(s.getConfigurationSection("min-price"), shopMinPrice, BigDecimal.ONE, false);
        shopDailyReset = TimeUtil.parseClock(s.get("limit-reset.daily-time", "00:00"));
        if (shopDailyReset == null) {
            shopDailyReset = new int[]{0, 0};
        }
        try {
            shopWeeklyDay = DayOfWeek.valueOf(s.getString("limit-reset.weekly-day", "MONDAY").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            shopWeeklyDay = DayOfWeek.MONDAY;
        }
        quantityButtons.clear();
        for (Object o : s.getList("quantity-buttons", List.of(1, 2, 4, 8, 16, 32))) {
            try {
                int n = Integer.parseInt(String.valueOf(o));
                if (n >= 1 && n <= 2304 && quantityButtons.size() < 7) {
                    quantityButtons.add(n);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (quantityButtons.isEmpty()) {
            quantityButtons.addAll(List.of(1, 2, 4, 8, 16, 32));
        }

        YamlConfiguration a = YamlFiles.load(plugin, new File(plugin.getDataFolder(), "auction.yml"), "auction.yml",
                Set.of("tax", "min-price", "anti-transfer.suspicious.low-price"));
        auctionCurrencies.clear();
        for (String id : a.getStringList("allowed-currencies")) {
            auctionCurrencies.add(id.toLowerCase(Locale.ROOT));
        }
        readMap(a.getConfigurationSection("tax"), auctionTax, BigDecimal.ZERO, true);
        readMap(a.getConfigurationSection("min-price"), auctionMinPrice, BigDecimal.ONE, false);
        durationMin = dur(a.getString("duration.min", "1h"), 3_600_000L);
        durationMax = dur(a.getString("duration.max", "7d"), 7 * 86_400_000L);
        if (durationMax < durationMin) {
            durationMax = durationMin;
        }
        durationDefault = Math.max(durationMin, Math.min(durationMax, dur(a.getString("duration.default", "2d"), 2 * 86_400_000L)));
        durationPresets.clear();
        for (String p : a.getStringList("duration.presets")) {
            long v = TimeUtil.parseDurationMillis(p);
            if (v >= durationMin && v <= durationMax && !durationPresets.contains(v) && durationPresets.size() < 20) {
                durationPresets.add(v);
            }
        }
        if (durationPresets.isEmpty()) {
            durationPresets.add(durationMin);
            if (durationDefault != durationMin) {
                durationPresets.add(durationDefault);
            }
            if (durationMax != durationDefault) {
                durationPresets.add(durationMax);
            }
        }
        durationPresets.sort(null);
        endingSoonMs = optionalDur(a.getString("notify.ending-soon", "1m"), 60_000L);
        newListingBroadcast = a.getBoolean("notify.new-listing.broadcast", true);
        newListingCooldownMs = optionalDur(a.getString("notify.new-listing.cooldown", "1m"), 60_000L);
        defaultListingLimit = MainConfig.clamp(a.getInt("default-listing-limit", 3), 0, 1000);
        minRaisePercent = percent(a.getString("bidding.min-raise-percent", "5"), new BigDecimal("5"));
        raisePresets.clear();
        for (Object o : a.getList("bidding.raise-presets", List.of(10, 100, 1000))) {
            try {
                BigDecimal v = new BigDecimal(String.valueOf(o).trim());
                if (v.signum() > 0 && v.compareTo(new BigDecimal("1000000000000")) <= 0 && !raisePresets.contains(v) && raisePresets.size() < 5) {
                    raisePresets.add(v);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (raisePresets.isEmpty()) {
            raisePresets.addAll(List.of(BigDecimal.TEN, new BigDecimal("100"), new BigDecimal("1000")));
        }
        raisePresets.sort(null);
        knockIntervalMs = MainConfig.clamp(a.getInt("bidding.knock.interval-minutes", 5), 1, 1440) * 60_000L;
        knockCount = MainConfig.clamp(a.getInt("bidding.knock.count", 3), 1, 20);
        penaltyBanDays = MainConfig.clamp(a.getInt("penalty.ban-days", 7), 0, 36500);
        penaltyFinePercent = percent(a.getString("penalty.fine-percent", "10"), new BigDecimal("10"));

        bannedTags.clear();
        for (String spec : a.getStringList("banned-tags")) {
            TagRule rule = tagRule(spec);
            if (rule == null) {
                plugin.getLogger().warning(ConsoleText.t("banned-tag-invalid", "tag", spec));
            } else if (bannedTags.size() < 100) {
                bannedTags.add(rule);
            }
        }
        buyDelayMs = optionalDur(a.getString("anti-transfer.buy-delay", "5m"), 300_000L);
        suspiciousEnabled = a.getBoolean("anti-transfer.suspicious.enabled", true);
        readMap(a.getConfigurationSection("anti-transfer.suspicious.low-price"), suspiciousLowPrice, BigDecimal.ZERO, false);
        suspiciousQuickMs = optionalDur(a.getString("anti-transfer.suspicious.quick-buy", "10m"), 600_000L);
        suspiciousRepeatCount = MainConfig.clamp(a.getInt("anti-transfer.suspicious.repeat-count", 2), 0, 1000);
    }

    /** 「命名空間:鍵」或「命名空間:鍵=值」；格式錯誤回傳 null。 */
    private static TagRule tagRule(String spec) {
        if (spec == null) {
            return null;
        }
        String s = spec.trim();
        String value = null;
        int eq = s.indexOf('=');
        if (eq >= 0) {
            value = s.substring(eq + 1).trim();
            s = s.substring(0, eq).trim();
            if (value.isEmpty()) {
                value = null;
            }
        }
        if (s.indexOf(':') <= 0) {
            return null;
        }
        try {
            NamespacedKey key = NamespacedKey.fromString(s.toLowerCase(Locale.ROOT));
            return key == null ? null : new TagRule(key, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static long dur(String s, long fallback) {
        long v = TimeUtil.parseDurationMillis(s);
        return v > 0 ? v : fallback;
    }

    /** 可關閉的時間長度：0、off、空白 = 0；格式錯誤用預設值。 */
    private static long optionalDur(String s, long fallback) {
        String t = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() || t.equals("0") || t.equals("off") || t.equals("false")) {
            return 0;
        }
        long v = TimeUtil.parseDurationMillis(t);
        return v > 0 ? v : fallback;
    }

    private static BigDecimal percent(String s, BigDecimal fallback) {
        try {
            BigDecimal b = new BigDecimal(s.trim());
            return b.signum() < 0 || b.compareTo(new BigDecimal("1000")) > 0 ? fallback : b;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static void readMap(ConfigurationSection sec, Map<String, BigDecimal> out, BigDecimal fallback, boolean isPercent) {
        out.clear();
        if (sec == null) {
            return;
        }
        for (String k : sec.getKeys(false)) {
            try {
                BigDecimal v = new BigDecimal(String.valueOf(sec.get(k)).trim());
                if (v.signum() < 0 || (isPercent && v.compareTo(new BigDecimal("100")) > 0)) {
                    v = fallback;
                }
                out.put(k.toLowerCase(Locale.ROOT), v);
            } catch (RuntimeException e) {
                out.put(k.toLowerCase(Locale.ROOT), fallback);
            }
        }
    }

    public BigDecimal shopTax(String currency) {
        return shopTax.getOrDefault(currency, BigDecimal.ZERO);
    }

    public BigDecimal shopMin(String currency) {
        return shopMinPrice.getOrDefault(currency, BigDecimal.ONE);
    }

    public BigDecimal auctionTax(String currency) {
        return auctionTax.getOrDefault(currency, BigDecimal.ZERO);
    }

    public BigDecimal auctionMin(String currency) {
        return auctionMinPrice.getOrDefault(currency, BigDecimal.ONE);
    }

    /** 可疑交易的低價：成交價不超過該幣別的門檻；沒設門檻的幣別一律不算。 */
    public boolean suspiciousLow(String currency, BigDecimal price) {
        BigDecimal limit = currency == null ? null : suspiciousLowPrice.get(currency.toLowerCase(Locale.ROOT));
        return limit != null && limit.signum() > 0 && price != null && price.compareTo(limit) <= 0;
    }
}
