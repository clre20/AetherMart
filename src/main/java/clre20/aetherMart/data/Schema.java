package clre20.aetherMart.data;

import java.sql.SQLException;
import java.util.List;

/** 資料表（SQLite／MySQL 共用；型別代號見 SqlStore）。MySQL 的長文字不能有預設值、不能直接建索引，這些欄位用 {key}（VARCHAR）。 */
final class Schema {

    /** 搬移順序。 */
    static final List<String> TABLES = List.of("auctions", "bids", "claims", "trades", "purchase_counts", "penalties",
            "debts", "settings", "notify_queue", "daily_receipts", "banned_items", "meta");

    private Schema() {
    }

    static void create(SqlStore st) throws SQLException {
        {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS auctions (
                      id {id},
                      seller {key} NOT NULL, seller_name {key} NOT NULL,
                      mode {key} NOT NULL, currency {key} NOT NULL, price {key} NOT NULL,
                      items {blob} NOT NULL, created {int} NOT NULL, ends {int} NOT NULL,
                      phase {key} NOT NULL, knock {int} NOT NULL DEFAULT 0, next_knock {int} NOT NULL DEFAULT 0,
                      receipt {key} NOT NULL DEFAULT '')""");
            // 1.7.0：賣家設定的每次加價金額；'0' = 不限（照 auction.yml 的百分比規則）
            st.addColumn("auctions", "min_raise", "{key} NOT NULL DEFAULT '0'");
            // bids 沒有主鍵；MySQL 沒有 rowid，另外加自動編號（依出價順序排序用）
            st.execute("CREATE TABLE IF NOT EXISTS bids (" + (st.mysql() ? "id {id}, " : "")
                    + "auction_id {int} NOT NULL, bidder {key} NOT NULL, bidder_name {key} NOT NULL, "
                    + "amount {key} NOT NULL, `time` {int} NOT NULL)");
            st.createIndex("bids_auction", "bids", "auction_id", false);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS claims (
                      id {id}, owner {key} NOT NULL, kind {key} NOT NULL,
                      items {blob}, currency {key}, amount {key}, source {key} NOT NULL, created {int} NOT NULL)""");
            st.createIndex("claims_owner", "claims", "owner", false);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS trades (
                      id {id}, time {int} NOT NULL, type {key} NOT NULL,
                      actor {key}, actor_name {key}, other {key}, other_name {key},
                      currency {key}, amount {key}, tax {key}, summary {text}, auction_id {int}, receipt {key})""");
            st.createIndex("trades_time", "trades", "`time`", false);
            st.createIndex("trades_actor", "trades", "actor", false);
            st.createIndex("trades_other", "trades", "other", false);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS purchase_counts (
                      player {key} NOT NULL, product {key} NOT NULL, period {key} NOT NULL, count {int} NOT NULL,
                      PRIMARY KEY (player, product, period))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS penalties (
                      player {key} PRIMARY KEY, name {key} NOT NULL, `until` {int} NOT NULL, reason {text})""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS debts (
                      player {key} NOT NULL, currency {key} NOT NULL, amount {key} NOT NULL,
                      PRIMARY KEY (player, currency))""");
            st.execute("CREATE TABLE IF NOT EXISTS settings (player {key} PRIMARY KEY, flags {int} NOT NULL)");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS notify_queue (
                      id {id}, created {int} NOT NULL, target {key} NOT NULL,
                      player {key}, kind {key} NOT NULL, payload {text} NOT NULL, attempts {int} NOT NULL DEFAULT 0)""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS daily_receipts (
                      id {id}, time {int} NOT NULL, player {key} NOT NULL,
                      player_name {key} NOT NULL, flag {int} NOT NULL, payload {text} NOT NULL)""");
            st.createIndex("daily_receipts_player", "daily_receipts", "player, `time`", false);
            st.createIndex("daily_receipts_time", "daily_receipts", "`time`", false);
            st.execute("CREATE TABLE IF NOT EXISTS banned_items (id {id}, material {key} NOT NULL, item {blob} NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS meta (`key` {key} PRIMARY KEY, `value` {text} NOT NULL)");
        }
    }
}
