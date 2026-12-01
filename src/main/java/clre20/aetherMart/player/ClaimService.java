package clre20.aetherMart.player;

import clre20.aetherMart.AetherMart;
import clre20.aetherMart.currency.Currency;
import clre20.aetherMart.util.ItemCodec;
import clre20.aetherMart.util.Vars;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** 領取箱：當下給不了的物品與錢都放這裡，物品永遠不會掉在地上。 */
public final class ClaimService {

    public enum Result { OK, PARTIAL, NO_SPACE, UNAVAILABLE, BUSY }

    private final AetherMart plugin;
    private final Map<UUID, List<ClaimEntry>> online = new HashMap<>();

    /** 資料庫已刪除（或扣減）、但還沒在主執行緒發出去的領取；關服或重載時由 {@link #shutdown()} 寫回領取箱。 */
    private record Pending(ClaimEntry entry, byte[] blob) {
    }

    private final Map<Long, Pending> inflight = new ConcurrentHashMap<>();
    private final AtomicLong tokens = new AtomicLong();

    public ClaimService(AetherMart plugin) {
        this.plugin = plugin;
    }

    public void load(UUID id, Runnable then) {
        plugin.db().submit(c -> read(c, id)).thenAccept(list -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (Bukkit.getPlayer(id) == null) {
                return;
            }
            online.put(id, list);
            if (then != null) {
                then.run();
            }
        }));
    }

    public void unload(UUID id) {
        online.remove(id);
    }

    public void clear() {
        online.clear();
    }

    /** null = 尚未載入。 */
    public List<ClaimEntry> list(UUID id) {
        return online.get(id);
    }

    public int count(UUID id) {
        List<ClaimEntry> l = online.get(id);
        return l == null ? 0 : l.size();
    }

    private List<ClaimEntry> read(Connection c, UUID owner) throws SQLException {
        List<ClaimEntry> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id, kind, items, currency, amount, source, created FROM claims WHERE owner=? ORDER BY id")) {
            ps.setString(1, owner.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        ClaimEntry.Kind kind = ClaimEntry.Kind.valueOf(rs.getString(2));
                        List<ItemStack> items = kind == ClaimEntry.Kind.ITEMS ? ItemCodec.decodeList(rs.getBytes(3)) : List.of();
                        BigDecimal amount = rs.getString(5) == null ? null : new BigDecimal(rs.getString(5));
                        ClaimEntry.Source src;
                        try {
                            src = ClaimEntry.Source.valueOf(rs.getString(6));
                        } catch (IllegalArgumentException e) {
                            src = ClaimEntry.Source.RETURNED;
                        }
                        out.add(new ClaimEntry(rs.getLong(1), owner, kind, new ArrayList<>(items), rs.getString(4), amount, src, rs.getLong(7)));
                    } catch (RuntimeException e) {
                        plugin.getLogger().warning(clre20.aetherMart.config.ConsoleText.t("claim-unreadable", "id", rs.getLong(1), "reason", e.getMessage()));
                    }
                }
            }
        }
        return out;
    }

    /** 加入領取箱（寫入資料庫後，線上玩家的清單同步更新並提醒）。 */
    public CompletableFuture<Void> add(ClaimEntry e) {
        byte[] blob = e.kind == ClaimEntry.Kind.ITEMS ? ItemCodec.encodeList(e.items) : null;
        CompletableFuture<Void> done = new CompletableFuture<>();
        plugin.db().submit(c -> insert(c, e, blob)).whenComplete((id, err) -> {
            if (err != null) {
                plugin.activity().log("ERROR", "claim insert failed for " + e.owner + ": " + err);
                done.complete(null);
                return;
            }
            e.id = id;
            if (!plugin.isEnabled()) {
                done.complete(null);
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                List<ClaimEntry> l = online.get(e.owner);
                if (l != null) {
                    l.add(e);
                }
                Player p = Bukkit.getPlayer(e.owner);
                if (p != null) {
                    remind(p, 1);
                }
                done.complete(null);
            });
        });
        plugin.activity().log("CLAIM", "+ " + e.owner + " " + e.source + " " + describe(e));
        return done;
    }

    private static long insert(Connection c, ClaimEntry e, byte[] blob) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO claims(owner,kind,items,currency,amount,source,created) VALUES(?,?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, e.owner.toString());
            ps.setString(2, e.kind.name());
            ps.setBytes(3, blob);
            ps.setString(4, e.currency);
            ps.setString(5, e.amount == null ? null : e.amount.toPlainString());
            ps.setString(6, e.source.name());
            ps.setLong(7, e.created);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public void remind(Player p, int added) {
        plugin.messages().send(p, added > 0 ? "claim.new" : "claim.reminder", Vars.of("count", count(p.getUniqueId())));
        p.sendMessage(plugin.messages().get("claim.open-link", Vars.of())
                .clickEvent(ClickEvent.runCommand("/aethermart claim")));
    }

    /**
     * 領取一筆；在主執行緒呼叫，結果在主執行緒交給 done。
     * 先在資料庫刪除（或扣減）這筆紀錄，成功後才發放，所以資料庫失敗或伺服器在中途崩潰時不會重複發放；
     * 發放時若背包已經變滿、存款失敗或玩家已離線，沒發出去的部分寫回領取箱。
     */
    public void claim(Player p, ClaimEntry e, java.util.function.Consumer<Result> done) {
        List<ClaimEntry> l = online.get(p.getUniqueId());
        if (l == null || !l.contains(e) || e.busy || e.id == 0) {
            done.accept(Result.BUSY);
            return;
        }
        UUID owner = p.getUniqueId();
        long id = e.id;
        if (e.kind == ClaimEntry.Kind.MONEY) {
            Currency cur = plugin.currencies().get(e.currency);
            if (cur == null || !cur.available()) {
                done.accept(Result.UNAVAILABLE);
                return;
            }
            e.busy = true;
            long token = tokens.incrementAndGet();
            Pending back = new Pending(ClaimEntry.money(owner, e.currency, e.amount, e.source), null);
            plugin.db().submit(c -> deleteAndTrack(c, id, null, token, back)).whenComplete((rows, err) -> sync(() -> {
                e.busy = false;
                if (err != null || rows == null || rows != 1) {
                    done.accept(Result.UNAVAILABLE);
                    return;
                }
                l.remove(e);
                if (inflight.remove(token) == null) {
                    // 關服時已寫回領取箱
                    done.accept(Result.UNAVAILABLE);
                    return;
                }
                Player now = Bukkit.getPlayer(owner);
                Currency c2 = plugin.currencies().get(e.currency);
                if (now == null || c2 == null || !c2.available() || !c2.provider().deposit(now, e.amount)) {
                    // 已從資料庫刪除但沒存進去：寫回一筆新的領取紀錄
                    add(ClaimEntry.money(owner, e.currency, e.amount, e.source));
                    done.accept(Result.UNAVAILABLE);
                    return;
                }
                plugin.activity().log("CLAIM", "- " + now.getName() + " money " + c2.format(e.amount));
                done.accept(Result.OK);
            }));
            return;
        }
        // 先用背包複本模擬，算出這次放得下多少
        List<ItemStack> remaining = simulateLeft(p, e.items);
        if (total(remaining) == total(e.items)) {
            done.accept(Result.NO_SPACE);
            return;
        }
        List<ItemStack> give = subtract(e.items, remaining);
        byte[] blob = remaining.isEmpty() ? null : ItemCodec.encodeList(remaining);
        e.busy = true;
        long token = tokens.incrementAndGet();
        Pending back = new Pending(ClaimEntry.items(owner, give, e.source), ItemCodec.encodeList(give));
        plugin.db().submit(c -> deleteAndTrack(c, id, remaining.isEmpty() ? null : blob, token, back)).whenComplete((rows, err) -> sync(() -> {
            e.busy = false;
            if (err != null || rows == null || rows != 1) {
                done.accept(Result.UNAVAILABLE);
                return;
            }
            if (remaining.isEmpty()) {
                l.remove(e);
            } else {
                e.items = remaining;
            }
            if (inflight.remove(token) == null) {
                // 關服時已寫回領取箱
                done.accept(Result.UNAVAILABLE);
                return;
            }
            Player now = Bukkit.getPlayer(owner);
            List<ItemStack> undelivered = new ArrayList<>();
            if (now == null) {
                undelivered.addAll(give);
            } else {
                undelivered.addAll(now.getInventory().addItem(give.stream().map(ItemStack::clone).toArray(ItemStack[]::new)).values());
            }
            if (!undelivered.isEmpty()) {
                add(ClaimEntry.items(owner, undelivered, e.source));
            }
            plugin.activity().log("CLAIM", (remaining.isEmpty() ? "- " : "~ ") + (now == null ? owner.toString() : now.getName())
                    + " " + describe(e));
            done.accept(remaining.isEmpty() && undelivered.isEmpty() ? Result.OK : Result.PARTIAL);
        }));
    }

    private void sync(Runnable r) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, r);
        }
    }

    /**
     * 在資料庫執行緒刪除（keep 為 null）或改成剩下的物品，成功時把要發的內容登記為待發放；
     * 兩件事在同一個執行緒依序完成，關服時排在後面的 {@link #shutdown()} 一定看得到這筆登記。
     */
    private int deleteAndTrack(Connection c, long id, byte[] keep, long token, Pending back) throws SQLException {
        int rows = keep == null ? deleteRow(c, id) : updateRow(c, id, keep);
        if (rows == 1) {
            inflight.put(token, back);
        }
        return rows;
    }

    /**
     * 關服或重載時呼叫（在關閉資料庫之前、主執行緒）：資料庫已刪除但還沒發出去的領取，寫回領取箱。
     * 這個工作排在資料庫佇列最後，前面已送出的刪除都會先完成並登記。
     */
    public void shutdown() {
        try {
            int restored = plugin.db().call(c -> {
                int n = 0;
                for (Map.Entry<Long, Pending> p : inflight.entrySet()) {
                    insert(c, p.getValue().entry(), p.getValue().blob());
                    inflight.remove(p.getKey());
                    n++;
                }
                return n;
            }, 30);
            if (restored > 0) {
                plugin.getLogger().info(clre20.aetherMart.config.ConsoleText.t("claim-restored", "count", restored));
            }
        } catch (Exception ex) {
            for (Pending p : inflight.values()) {
                plugin.getLogger().severe(clre20.aetherMart.config.ConsoleText.t("claim-restore-failed",
                        "player", p.entry().owner, "content", describe(p.entry())));
            }
        }
        inflight.clear();
    }

    private static int deleteRow(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM claims WHERE id=?")) {
            ps.setLong(1, id);
            return ps.executeUpdate();
        }
    }

    private static int updateRow(Connection c, long id, byte[] blob) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE claims SET items=? WHERE id=?")) {
            ps.setBytes(1, blob);
            ps.setLong(2, id);
            return ps.executeUpdate();
        }
    }

    /** 在背包內容的複本上放入，回傳放不下的物品（不動到玩家的背包）。 */
    private static List<ItemStack> simulateLeft(Player p, List<ItemStack> items) {
        ItemStack[] contents = p.getInventory().getStorageContents();
        org.bukkit.inventory.Inventory copy = Bukkit.createInventory(null, ((contents.length + 8) / 9) * 9);
        for (int i = 0; i < contents.length; i++) {
            copy.setItem(i, contents[i] == null ? null : contents[i].clone());
        }
        for (int i = contents.length; i < copy.getSize(); i++) {
            // 補齊到 9 的倍數的多餘格子先佔住，不算可用空間
            copy.setItem(i, new ItemStack(org.bukkit.Material.BARRIER));
        }
        return new ArrayList<>(copy.addItem(items.stream().map(ItemStack::clone).toArray(ItemStack[]::new)).values());
    }

    /** all 扣掉 left（相同物品依序扣），得到這次要發的物品。 */
    private static List<ItemStack> subtract(List<ItemStack> all, List<ItemStack> left) {
        List<ItemStack> leftCopy = new ArrayList<>();
        for (ItemStack i : left) {
            leftCopy.add(i.clone());
        }
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack i : all) {
            int amount = i.getAmount();
            for (ItemStack r : leftCopy) {
                if (amount == 0) {
                    break;
                }
                if (r.getAmount() > 0 && r.isSimilar(i)) {
                    int take = Math.min(amount, r.getAmount());
                    r.setAmount(r.getAmount() - take);
                    amount -= take;
                }
            }
            if (amount > 0) {
                ItemStack g = i.clone();
                g.setAmount(amount);
                out.add(g);
            }
        }
        return out;
    }

    private static int total(Collection<ItemStack> items) {
        int n = 0;
        for (ItemStack i : items) {
            n += i.getAmount();
        }
        return n;
    }

    public String describe(ClaimEntry e) {
        if (e.kind == ClaimEntry.Kind.MONEY) {
            Currency c = plugin.currencies().get(e.currency);
            return c == null ? e.amount + " " + e.currency : c.format(e.amount);
        }
        StringBuilder sb = new StringBuilder();
        for (ItemStack i : e.items) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(plugin.names().name(i)).append(" x").append(i.getAmount());
            if (sb.length() > 300) {
                sb.append("…");
                break;
            }
        }
        return sb.toString();
    }
}
