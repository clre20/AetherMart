package clre20.aetherMart.discord;

import clre20.aetherMart.AetherMart;
import clre20.aetherMart.config.ConsoleText;
import clre20.aetherMart.pdf.Receipt;
import clre20.aetherMart.util.TimeUtil;
import clre20.aetherMart.util.Vars;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.Splitter;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

/**
 * Discord 通知佇列：所有通知先排入（存在資料庫），單一發送執行緒依序送出。
 * <ul>
 *   <li>個人私訊、管理員（每筆交易卡片＋每日彙整）、每日收據分成三條佇列，互不阻塞；個人與管理員輪流送。</li>
 *   <li>每次挑「已到重試時間」的第一則，不會因為最前面那則在等重試就整條卡住。</li>
 *   <li>失敗依 DiscordLink 回的原因處理：不會成功的（關私訊、沒權限、頻道不存在）直接放棄，其他的退避重試。</li>
 * </ul>
 * 平時每則間隔 send-interval-ms；佇列超過 peak-threshold 時進入尖峰模式，同一人 merge-window 內的通知合併成一則（PDF 合併成一份）。
 * 這個類別不引用 DiscordLink 或 JDA，沒裝 DiscordLink 時也能載入。
 */
public final class Notifier {

    private static final long EXPIRE_MS = 24 * 3_600_000L;
    private static final long MAX_FILE = 8L * 1024 * 1024;
    /** 單一玩家排隊中的私訊上限（防止反覆上架／下架灌爆佇列）。 */
    private static final int MAX_PER_PLAYER = 30;
    /** 每條佇列的上限；超過時只收違約、每日彙整與每日收據。 */
    private static final int MAX_QUEUE = 5000;
    /** 每次 tick 最多清掉幾則過期通知，避免一次刪太多。 */
    private static final int EXPIRE_PER_TICK = 50;
    private static final int DETAIL_LINES = 10;
    private static final long ADMIN_WARN_GAP = 10 * 60_000L;
    /** 測試用：-Daethermart.debug.dryRunReceipts=true 時每日收據不真的寄，PDF 存到 debug-receipts/（平常不需要）。 */
    private static final boolean DRY_RUN = Boolean.getBoolean("aethermart.debug.dryRunReceipts");

    private final AetherMart plugin;
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    /** 個人私訊。 */
    private final Deque<Notice> queue = new ConcurrentLinkedDeque<>();
    /** 管理員頻道：每筆交易卡片與每日彙整。 */
    private final Deque<Notice> adminQueue = new ConcurrentLinkedDeque<>();
    /** 每日收據另外排隊，依 daily-receipts.interval-ms 一位一位寄，不擋其他通知。 */
    private final Deque<Notice> receiptQueue = new ConcurrentLinkedDeque<>();
    private long lastReceiptRun;
    private boolean adminTurn;
    private long lastAdminWarn;
    private ScheduledExecutorService sender;

    public Notifier(AetherMart plugin) {
        this.plugin = plugin;
    }

    public void load() throws Exception {
        List<Notice> list = plugin.db().call(c -> {
            List<Notice> out = new ArrayList<>();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT id, payload, attempts FROM notify_queue ORDER BY id")) {
                while (rs.next()) {
                    try {
                        Notice n = gson.fromJson(rs.getString(2), Notice.class);
                        n.id = rs.getLong(1);
                        n.attempts = rs.getInt(3);
                        out.add(n);
                    } catch (RuntimeException e) {
                        plugin.getLogger().warning(ConsoleText.t("notice-unreadable", "id", rs.getLong(1)));
                    }
                }
            }
            return out;
        }, 30);
        for (Notice n : list) {
            queueOf(n).add(n);
        }
    }

    public void start() {
        long interval = plugin.config().sendIntervalMs;
        sender = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "AetherMart-Discord");
            t.setDaemon(true);
            return t;
        });
        sender.scheduleWithFixedDelay(this::tickSafe, 3000, interval, TimeUnit.MILLISECONDS);
        sender.scheduleWithFixedDelay(this::receiptTickSafe, 5000, 500, TimeUnit.MILLISECONDS);
        sender.scheduleWithFixedDelay(() -> plugin.renderer().releaseIfIdle(), 1, 1, TimeUnit.MINUTES);
    }

    public int size() {
        return queue.size() + adminQueue.size() + receiptQueue.size();
    }

    private Deque<Notice> queueOf(Notice n) {
        if (n.target == null) {
            return queue;
        }
        return switch (n.target) {
            case Notice.RECEIPTS -> receiptQueue;
            case Notice.ADMIN, Notice.DAILY, Notice.MARKET -> adminQueue;
            default -> queue;
        };
    }

    // ---------------- 排入 ----------------

    private boolean botConfigured() {
        return plugin.bot().configured();
    }

    public void personal(UUID player, String name, int flag, String key, Map<String, String> vars, Receipt receipt) {
        debugDump(receipt);
        if (!plugin.config().personalEnabled || !botConfigured()) {
            return;
        }
        if (receipt != null && plugin.dailyReceipts().handles(key)) {
            plugin.dailyReceipts().store(player, name, flag, receipt);
            return;
        }
        Notice n = new Notice();
        n.target = Notice.PERSONAL;
        n.player = player.toString();
        n.playerName = name;
        n.flag = flag;
        n.key = key;
        n.vars.putAll(vars);
        n.receipt = receipt;
        boolean penalty = key.endsWith(".penalty");
        if (!penalty && (queue.size() >= MAX_QUEUE || pendingFor(n.player) >= MAX_PER_PLAYER)) {
            plugin.activity().log("DISCORD", "skipped " + key + " to " + name + " (queue limit)");
            return;
        }
        enqueue(n);
    }

    private int pendingFor(String player) {
        int count = 0;
        for (Notice q : queue) {
            if (player.equals(q.player)) {
                count++;
            }
        }
        return count;
    }

    /** 測試用：-Daethermart.debug.receipts=true 時把每份個人明細另存到 debug-receipts/（平常不需要）。 */
    private void debugDump(Receipt receipt) {
        if (receipt == null || !Boolean.getBoolean("aethermart.debug.receipts")) {
            return;
        }
        File dir = new File(plugin.getDataFolder(), "debug-receipts");
        String gen = generated();
        plugin.worker().execute(() -> {
            try {
                Files.createDirectories(dir.toPath());
                byte[] data = plugin.renderer().receipt(receipt, gen);
                Files.write(new File(dir, receipt.kind + "-" + receipt.number + ".pdf").toPath(), data);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, ConsoleText.t("debug-receipt-failed"), e);
            }
        });
    }

    public void admin(String key, Map<String, String> vars) {
        if (!botConfigured() || plugin.config().adminChannel.isEmpty() || !plugin.config().adminPerTrade) {
            return;
        }
        Notice n = new Notice();
        n.target = Notice.ADMIN;
        n.key = key;
        n.vars.putAll(vars);
        if (adminQueue.size() >= MAX_QUEUE) {
            plugin.activity().log("DISCORD", "skipped admin " + key + " (queue limit)");
            return;
        }
        enqueue(n);
    }

    /** 公開頻道卡片（新拍賣上架）；沒設定頻道就不發。 */
    public void market(String key, Map<String, String> vars) {
        if (!botConfigured() || marketChannel() == null) {
            return;
        }
        if (adminQueue.size() >= MAX_QUEUE) {
            plugin.activity().log("DISCORD", "skipped market " + key + " (queue limit)");
            return;
        }
        Notice n = new Notice();
        n.target = Notice.MARKET;
        n.key = key;
        n.vars.putAll(vars);
        enqueue(n);
    }

    public void daily(String fileName, Map<String, String> vars, boolean empty) {
        if (!botConfigured()) {
            plugin.activity().log("DISCORD", "daily report not queued: DiscordLink not available");
            return;
        }
        if (plugin.config().adminChannel.isEmpty()) {
            plugin.activity().log("DISCORD", "daily report not queued: discord.admin.channel-id is empty");
            return;
        }
        Notice n = new Notice();
        n.target = Notice.DAILY;
        n.key = empty ? "discord.daily.empty" : "discord.daily.report";
        n.file = fileName;
        n.vars.putAll(vars);
        enqueue(n);
    }

    /** 每日結算時呼叫：替一位玩家排一則每日收據（PDF 等輪到他時才產生）。 */
    public void receipts(String player, String name, long from, long to) {
        Notice n = new Notice();
        n.target = Notice.RECEIPTS;
        n.player = player;
        n.playerName = name;
        n.key = "discord.dm.daily-receipts";
        n.from = from;
        n.to = to;
        enqueue(n);
    }

    private void enqueue(Notice n) {
        n.created = System.currentTimeMillis();
        String json = gson.toJson(n);
        queueOf(n).add(n);
        plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO notify_queue(created,target,player,kind,payload,attempts) VALUES(?,?,?,?,?,0)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, n.created);
                ps.setString(2, n.target);
                ps.setString(3, n.player);
                ps.setString(4, n.key);
                ps.setString(5, json);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            }
        }).thenAccept(id -> {
            n.id = id;
            if (n.gone) {
                deleteRow(id);
            }
        });
        plugin.activity().log("DISCORD", "queued " + n.target + " " + n.key + (n.playerName == null ? "" : " to " + n.playerName));
    }

    // ---------------- 發送 ----------------

    private void tickSafe() {
        try {
            tick();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, ConsoleText.t("discord-send-error"), t);
        }
    }

    /** 個人與管理員佇列輪流，每次送一則（或尖峰時合併的一組）。 */
    private void tick() {
        if (!plugin.bot().ready()) {
            return;
        }
        long now = System.currentTimeMillis();
        Deque<Notice> first = adminTurn ? adminQueue : queue;
        Deque<Notice> second = adminTurn ? queue : adminQueue;
        adminTurn = !adminTurn;
        Notice head = pick(first, now);
        Deque<Notice> from = first;
        if (head == null) {
            head = pick(second, now);
            from = second;
        }
        if (head == null) {
            return;
        }
        List<Notice> group = new ArrayList<>();
        group.add(head);
        if (Notice.PERSONAL.equals(head.target) || Notice.ADMIN.equals(head.target) || Notice.MARKET.equals(head.target)) {
            if (from.size() > plugin.config().peakThreshold) {
                long until = head.created + plugin.config().mergeWindowMs;
                String key = head.groupKey();
                for (Notice n : from) {
                    if (n != head && n.retryAt <= now && n.created <= until && key.equals(n.groupKey())) {
                        group.add(n);
                    }
                }
            }
        }
        SendOutcome out;
        try {
            out = switch (head.target) {
                case Notice.PERSONAL -> sendPersonal(group);
                case Notice.ADMIN -> sendAdmin(group);
                case Notice.MARKET -> sendMarket(group);
                case Notice.DAILY -> sendDaily(head);
                default -> SendOutcome.drop("unknown target " + head.target);
            };
        } catch (TimeoutException e) {
            out = SendOutcome.retry("timed out waiting for DiscordLink");
        } catch (Exception e) {
            out = SendOutcome.retry(e.toString());
        }
        handle(group, out);
    }

    /** 挑第一則已到重試時間的通知；順手清掉過期的（每日彙整不會過期）。 */
    private Notice pick(Deque<Notice> from, long now) {
        int expired = 0;
        for (Iterator<Notice> it = from.iterator(); it.hasNext(); ) {
            Notice n = it.next();
            if (!Notice.DAILY.equals(n.target) && now - n.created > EXPIRE_MS) {
                if (expired++ < EXPIRE_PER_TICK) {
                    drop(n, "expired (older than 24h)");
                }
                continue;
            }
            if (n.retryAt <= now) {
                return n;
            }
        }
        return null;
    }

    private void handle(List<Notice> group, SendOutcome out) {
        if (out == null || group.isEmpty()) {
            return;
        }
        Notice head = group.get(0);
        switch (out.kind()) {
            case SENT -> {
                for (Notice n : group) {
                    remove(n);
                }
                plugin.activity().log("DISCORD", "sent " + head.target + " " + head.key + (group.size() > 1 ? " (merged " + group.size() + ")" : "")
                        + (head.playerName == null ? "" : " to " + head.playerName));
            }
            case DROP -> {
                for (Notice n : group) {
                    drop(n, out.reason());
                }
            }
            case TOO_LARGE -> {
                // 不附檔重送；本身就沒附件的話就放棄
                boolean hadFile = false;
                for (Notice n : group) {
                    if (!n.noFile) {
                        n.noFile = true;
                        hadFile = true;
                    }
                }
                if (hadFile) {
                    plugin.activity().log("DISCORD", head.target + " " + head.key + ": attachment rejected, resending without it: " + out.reason());
                    retry(group, out.reason());
                } else {
                    for (Notice n : group) {
                        drop(n, out.reason());
                    }
                }
            }
            case RETRY -> retry(group, out.reason());
        }
    }

    private static int maxAttempts(Notice n) {
        return switch (n.target == null ? "" : n.target) {
            case Notice.DAILY -> 12;
            case Notice.ADMIN, Notice.RECEIPTS -> 5;
            default -> 3;
        };
    }

    private static long backoff(Notice n) {
        long ms = switch (n.target == null ? "" : n.target) {
            case Notice.DAILY, Notice.RECEIPTS -> 60_000L * n.attempts;
            case Notice.ADMIN -> 10_000L * n.attempts;
            default -> 5_000L * n.attempts;
        };
        return Math.min(ms, 10 * 60_000L);
    }

    private void retry(List<Notice> group, String why) {
        for (Notice n : group) {
            n.attempts++;
            int max = maxAttempts(n);
            if (n.attempts >= max) {
                drop(n, "failed " + max + " times: " + why);
                continue;
            }
            n.retryAt = System.currentTimeMillis() + backoff(n);
            plugin.activity().log("DISCORD", "retry " + n.attempts + "/" + max + " " + n.target + " " + n.key
                    + (n.playerName == null ? "" : " to " + n.playerName) + ": " + why);
            long id = n.id;
            int attempts = n.attempts;
            if (id > 0) {
                plugin.db().execute(c -> {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE notify_queue SET attempts=? WHERE id=?")) {
                        ps.setInt(1, attempts);
                        ps.setLong(2, id);
                        ps.executeUpdate();
                    }
                });
            }
        }
    }

    private void drop(Notice n, String why) {
        remove(n);
        if (Notice.RECEIPTS.equals(n.target)) {
            plugin.dailyReceipts().delete(n.player, n.from, n.to);
        }
        plugin.activity().log("DISCORD", "dropped " + n.target + " " + n.key + (n.playerName == null ? "" : " to " + n.playerName) + ": " + why);
        if (Notice.DAILY.equals(n.target)) {
            plugin.getLogger().warning(ConsoleText.t("daily-report-dropped", "reason", why));
        } else if (Notice.ADMIN.equals(n.target)) {
            long now = System.currentTimeMillis();
            if (now - lastAdminWarn > ADMIN_WARN_GAP) {
                lastAdminWarn = now;
                plugin.getLogger().warning(ConsoleText.t("admin-notice-dropped", "reason", why));
            }
        }
    }

    private void remove(Notice n) {
        n.gone = true;
        if (!queue.remove(n) && !adminQueue.remove(n)) {
            receiptQueue.remove(n);
        }
        deleteRow(n.id);
    }

    private void deleteRow(long id) {
        if (id <= 0) {
            return;
        }
        plugin.db().execute(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM notify_queue WHERE id=?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        });
    }

    private String generated() {
        return TimeUtil.format(System.currentTimeMillis(), plugin.config().zone, TimeUtil.DATE_TIME)
                + "（" + plugin.config().zone.getId() + "）";
    }

    private OutMessage message(String key, Map<String, String> vars, Color color, List<OutMessage.Attachment> files) {
        return new OutMessage(plugin.messages().plain(key + ".title", vars), plugin.messages().plain(key + ".description", vars), color,
                plugin.messages().plain("discord.footer", Vars.of("server", plugin.pdf().serverName())), files);
    }

    private DiscordPort port() {
        DiscordPort p = plugin.bot().port();
        if (p == null) {
            throw new IllegalStateException("DiscordLink not available");
        }
        return p;
    }

    private static long waitSeconds(List<OutMessage.Attachment> files) {
        return files == null || files.isEmpty() ? 20 : 60;
    }

    private SendOutcome await(java.util.concurrent.CompletableFuture<SendOutcome> f, List<OutMessage.Attachment> files) throws Exception {
        SendOutcome out = f.get(waitSeconds(files), TimeUnit.SECONDS);
        return out == null ? SendOutcome.retry("no result") : out;
    }

    /**
     * 送出一則嵌入＋附件；附件不只一份時第一份跟嵌入一起送，其餘一份一則，
     * 中途失敗時記下已送的份數，重試從下一份接著送。
     */
    private SendOutcome deliver(Notice n, OutMessage first, List<OutMessage.Attachment> parts, UUID dmPlayer, String channelId) throws Exception {
        DiscordPort port = port();
        List<OutMessage.Attachment> files = n.noFile || parts == null ? List.of() : parts;
        int total = Math.max(1, files.size());
        for (int i = n.sentParts; i < total; i++) {
            List<OutMessage.Attachment> one = files.isEmpty() ? List.of() : List.of(files.get(i));
            OutMessage m = i == 0 ? new OutMessage(first.title(), first.description(), first.color(), first.footer(), one)
                    : OutMessage.fileOnly(files.get(i));
            SendOutcome out = await(dmPlayer != null ? port.direct(dmPlayer, m) : port.channel(channelId, m), one);
            if (!out.ok()) {
                return out;
            }
            n.sentParts = i + 1;
        }
        return SendOutcome.sent();
    }

    /** 個人私訊（一則或尖峰合併的多則）。回傳 null 表示這組已處理完（全被玩家關掉或沒綁定）。 */
    private SendOutcome sendPersonal(List<Notice> group) throws Exception {
        Notice head = group.get(0);
        UUID player = UUID.fromString(head.player);
        int disabled = plugin.players().disabledNotifyDb(player).get(10, TimeUnit.SECONDS);
        List<Notice> keep = new ArrayList<>();
        for (Notice n : group) {
            if (n.flag != 0 && (disabled & n.flag) != 0) {
                remove(n);
                plugin.activity().log("DISCORD", "skipped " + n.key + " to " + n.playerName + ": turned off by player");
            } else {
                keep.add(n);
            }
        }
        group.clear();
        group.addAll(keep);
        if (keep.isEmpty()) {
            return null;
        }
        Optional<String> dc = plugin.links().discordId(player);
        if (dc.isEmpty()) {
            return SendOutcome.drop("player has no Discord link");
        }
        OutMessage msg;
        List<OutMessage.Attachment> files = new ArrayList<>();
        if (keep.size() == 1) {
            Notice n = keep.get(0);
            Color color = n.receipt == null ? plugin.pdf().theme() : plugin.pdf().type(n.receipt.kind).color();
            if (n.receipt != null && !n.noFile) {
                byte[] pdf = plugin.renderer().receipt(n.receipt, generated());
                if (pdf.length <= MAX_FILE) {
                    files.add(new OutMessage.Attachment("AetherMart-" + n.receipt.number + ".pdf", pdf));
                }
            }
            msg = message(n.key, n.vars, color, List.of());
        } else {
            StringBuilder lines = new StringBuilder();
            List<Receipt> receipts = new ArrayList<>();
            boolean noFile = false;
            for (Notice n : keep) {
                lines.append(plugin.messages().plain("discord.dm.combined.line", Vars.with(n.vars,
                        "title", plugin.messages().plain(n.key + ".title", n.vars)))).append('\n');
                if (n.receipt != null) {
                    receipts.add(n.receipt);
                }
                noFile |= n.noFile;
            }
            String period = TimeUtil.format(keep.get(0).created, plugin.config().zone, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    + " ～ " + TimeUtil.format(keep.get(keep.size() - 1).created, plugin.config().zone, DateTimeFormatter.ofPattern("HH:mm"));
            msg = message("discord.dm.combined", Vars.of("player", head.playerName, "count", keep.size(), "lines", lines.toString().trim()),
                    plugin.pdf().theme(), List.of());
            if (!receipts.isEmpty() && !noFile) {
                String number = receipts.get(0).number + "-M";
                byte[] pdf = plugin.renderer().combined(receipts, number, head.playerName, period, generated(),
                        "values.peak", Integer.MAX_VALUE);
                if (pdf.length <= MAX_FILE) {
                    files.add(new OutMessage.Attachment("AetherMart-" + number + ".pdf", pdf));
                }
            }
        }
        return await(port().direct(player, new OutMessage(msg.title(), msg.description(), msg.color(), msg.footer(), files)), files);
    }

    // ---------------- 管理員頻道 ----------------

    private String adminChannel() {
        String id = plugin.config().adminChannel;
        return id != null && id.matches("\\d{5,25}") ? id : null;
    }

    private SendOutcome sendAdmin(List<Notice> group) throws Exception {
        String channel = adminChannel();
        if (channel == null) {
            return SendOutcome.drop("discord.admin.channel-id is not a valid channel ID");
        }
        OutMessage msg;
        if (group.size() == 1) {
            msg = message(group.get(0).key, group.get(0).vars, plugin.pdf().theme(), List.of());
        } else {
            StringBuilder lines = new StringBuilder();
            for (Notice n : group) {
                lines.append("• ").append(plugin.messages().plain(n.key + ".title", n.vars)).append(" — ")
                        .append(plugin.messages().plain(n.key + ".description", n.vars).replace('\n', ' ')).append('\n');
            }
            msg = message("discord.admin.combined", Vars.of("count", group.size(), "lines", lines.toString().trim()), plugin.pdf().theme(), List.of());
        }
        return await(port().channel(channel, msg), List.of());
    }

    private String marketChannel() {
        String id = plugin.config().marketChannel;
        return id != null && id.matches("\\d{5,25}") ? id : null;
    }

    private SendOutcome sendMarket(List<Notice> group) throws Exception {
        String channel = marketChannel();
        if (channel == null) {
            return SendOutcome.drop("discord.market.channel-id is not a valid channel ID");
        }
        OutMessage msg;
        if (group.size() == 1) {
            msg = message(group.get(0).key, group.get(0).vars, plugin.pdf().theme(), List.of());
        } else {
            StringBuilder lines = new StringBuilder();
            for (Notice n : group) {
                lines.append("• ").append(plugin.messages().plain(n.key + ".line", n.vars)).append('\n');
            }
            msg = message("discord.market.combined", Vars.of("count", group.size(), "lines", lines.toString().trim()), plugin.pdf().theme(), List.of());
        }
        return await(port().channel(channel, msg), List.of());
    }

    private SendOutcome sendDaily(Notice n) throws Exception {
        String channel = adminChannel();
        if (channel == null) {
            return SendOutcome.drop("discord.admin.channel-id is not a valid channel ID");
        }
        OutMessage msg = message(n.key, n.vars, plugin.pdf().theme(), List.of());
        List<OutMessage.Attachment> parts = new ArrayList<>();
        if (n.file != null && n.file.matches("[A-Za-z0-9._-]{1,80}\\.pdf") && !n.noFile) {
            File f = new File(new File(plugin.getDataFolder(), "reports"), n.file);
            if (f.isFile()) {
                byte[] data = Files.readAllBytes(f.toPath());
                if (data.length <= MAX_FILE) {
                    parts.add(new OutMessage.Attachment(n.file, data));
                } else {
                    parts.addAll(split(data, n.file));
                }
            } else {
                plugin.activity().log("DISCORD", "daily report file missing, sending the card only: " + n.file);
            }
        }
        return deliver(n, msg, parts, null, channel);
    }

    // ---------------- 每日收據 ----------------

    private void receiptTickSafe() {
        try {
            receiptTick();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, ConsoleText.t("discord-receipt-error"), t);
        }
    }

    /** 每 500 ms 看一次；距離上一位未滿 interval-ms 就等，一次只處理一位玩家。 */
    private void receiptTick() {
        long now = System.currentTimeMillis();
        if (now - lastReceiptRun < plugin.config().dailyReceiptsIntervalMs || !(plugin.bot().ready() || DRY_RUN)) {
            return;
        }
        Notice head = null;
        for (Notice n : receiptQueue) {
            if (n.retryAt <= now) {
                head = n;
                break;
            }
        }
        if (head == null) {
            return;
        }
        lastReceiptRun = now;
        if (now - head.created > DailyReceipts.KEEP_MS) {
            drop(head, "expired (older than 7 days)");
            return;
        }
        List<Notice> one = new ArrayList<>(List.of(head));
        try {
            SendOutcome out = sendReceipts(head);
            if (out != null && out.ok()) {
                remove(head);
                plugin.dailyReceipts().delete(head.player, head.from, head.to);
            } else {
                handle(one, out);
            }
        } catch (TimeoutException e) {
            handle(one, SendOutcome.retry("timed out waiting for DiscordLink"));
        } catch (Exception e) {
            handle(one, SendOutcome.retry(e.toString()));
        } finally {
            lastReceiptRun = System.currentTimeMillis();
        }
    }

    /** 產生並寄出一位玩家的每日收據；SENT = 已處理完（寄出或沒東西可寄）。 */
    private SendOutcome sendReceipts(Notice n) throws Exception {
        UUID player = UUID.fromString(n.player);
        int disabled = plugin.players().disabledNotifyDb(player).get(10, TimeUnit.SECONDS);
        List<DailyReceipts.Row> rows = plugin.dailyReceipts().load(n.player, n.from, n.to).get(60, TimeUnit.SECONDS);
        List<Receipt> receipts = new ArrayList<>();
        for (DailyReceipts.Row row : rows) {
            if (row.flag() == 0 || (disabled & row.flag()) == 0) {
                receipts.add(row.receipt());
            }
        }
        if (receipts.isEmpty()) {
            plugin.activity().log("DISCORD", "daily receipts for " + n.playerName + ": nothing to send (" + rows.size() + " turned off)");
            return SendOutcome.sent();
        }
        Optional<String> dc = plugin.links().discordId(player);
        if (dc.isEmpty() && !DRY_RUN) {
            return SendOutcome.drop("player has no Discord link");
        }
        var zone = plugin.config().zone;
        DateTimeFormatter full = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        String period = TimeUtil.format(n.from, zone, full) + " ～ " + TimeUtil.format(n.to, zone, full);
        String number = "AM-R-" + TimeUtil.format(n.to - 1, zone, DateTimeFormatter.ofPattern("yyyyMMdd"));
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < receipts.size() && i < DETAIL_LINES; i++) {
            Receipt r = receipts.get(i);
            lines.append(plugin.messages().plain("discord.dm.daily-receipts.line", Vars.of(
                    "time", nz(r.summaryTime), "type", nz(r.summaryType), "amount", nz(r.summaryAmount), "receipt", nz(r.number)))).append('\n');
        }
        if (receipts.size() > DETAIL_LINES) {
            lines.append(plugin.messages().plain("discord.dm.daily-receipts.more", Vars.of("count", receipts.size() - DETAIL_LINES))).append('\n');
        }
        OutMessage msg = message("discord.dm.daily-receipts", Vars.of("player", n.playerName, "count", receipts.size(),
                "period", period, "lines", lines.toString().trim()), plugin.pdf().theme(), List.of());
        List<OutMessage.Attachment> parts = List.of();
        int size = 0;
        if (!n.noFile) {
            byte[] pdf = plugin.renderer().combined(receipts, number, n.playerName, period, generated(),
                    "values.daily-receipts", plugin.config().dailyReceiptsMaxPages);
            String fileName = "AetherMart-" + number + ".pdf";
            parts = pdf.length <= MAX_FILE ? List.of(new OutMessage.Attachment(fileName, pdf)) : split(pdf, fileName);
            size = pdf.length;
            if (DRY_RUN) {
                File dir = new File(plugin.getDataFolder(), "debug-receipts");
                Files.createDirectories(dir.toPath());
                Files.write(new File(dir, n.player + "-" + fileName).toPath(), pdf);
            }
        }
        if (DRY_RUN) {
            plugin.activity().log("DISCORD", "[dry-run] daily receipts for " + n.playerName + ": " + msg.title() + " | "
                    + msg.description().replace('\n', ' ') + " | files=" + parts.size());
            return SendOutcome.sent();
        }
        SendOutcome out = deliver(n, msg, parts, player, null);
        if (out.ok()) {
            plugin.activity().log("DISCORD", "sent daily receipts to " + n.playerName + " (" + receipts.size() + " receipt(s), "
                    + size / 1024 + " KB)");
        }
        return out;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** 太大的 PDF 依頁數平均切成多個檔案。 */
    private List<OutMessage.Attachment> split(byte[] data, String name) throws Exception {
        List<OutMessage.Attachment> out = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(data)) {
            int parts = (int) Math.ceil(data.length / (double) (MAX_FILE - 512 * 1024));
            int pages = doc.getNumberOfPages();
            int per = Math.max(1, (int) Math.ceil(pages / (double) parts));
            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(per);
            List<PDDocument> docs = splitter.split(doc);
            String base = name.substring(0, name.length() - 4);
            for (int i = 0; i < docs.size(); i++) {
                try (PDDocument d = docs.get(i)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    d.save(bos);
                    out.add(new OutMessage.Attachment(base + "-" + (i + 1) + "of" + docs.size() + ".pdf", bos.toByteArray()));
                }
            }
        }
        return out;
    }

    public void shutdown() {
        if (sender != null) {
            sender.shutdown();
            try {
                sender.awaitTermination(15, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
