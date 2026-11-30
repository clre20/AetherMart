package clre20.aetherMart.data;

import org.bukkit.plugin.java.JavaPlugin;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite（預設）或 MySQL：單一資料庫執行緒、單一連線，所有讀寫依序執行。主執行緒不碰資料庫。
 * 換資料庫類型時，啟動會先升級舊資料庫，再把資料搬到新的資料庫。
 */
public final class Database {

    @FunctionalInterface
    public interface SqlFunction<T> {
        T apply(Connection c) throws SQLException;
    }

    @FunctionalInterface
    public interface SqlAction {
        void run(Connection c) throws SQLException;
    }

    private final JavaPlugin plugin;
    private final SqlStore.Settings settings;
    private final Logger logger;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "AetherMart-DB");
        t.setDaemon(true);
        return t;
    });
    /** 只在資料庫執行緒使用。 */
    private SqlStore sql;

    public Database(JavaPlugin plugin, SqlStore.Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.logger = plugin.getLogger();
    }

    /** 開啟（換資料庫類型時會先升級舊資料庫再搬移，可能較久）。 */
    public void open() throws Exception {
        call(c -> null, 600);
    }

    /** 目前的連線：第一次開啟時建立與升級資料表；MySQL 斷線時自動重連。送出的 SQL 會自動轉成對應資料庫的寫法。 */
    private Connection conn() throws SQLException {
        if (sql == null) {
            // 搬移資料庫時的後台訊息用 messages.yml 的 database.*
            if (plugin instanceof clre20.aetherMart.AetherMart am) {
                SqlStore.setText((key, vars) -> {
                    java.util.Map<String, String> map = new java.util.HashMap<>();
                    for (int i = 0; i + 1 < vars.length; i += 2) {
                        map.put(String.valueOf(vars[i]), String.valueOf(vars[i + 1]));
                    }
                    return am.messages().plain("database." + key, map);
                });
            }
            sql = SqlStore.openAndMigrate(plugin, settings, Schema.TABLES, Schema::create);
            sql.sqlite("PRAGMA journal_mode=WAL");
            sql.sqlite("PRAGMA synchronous=NORMAL");
            sql.sqlite("PRAGMA foreign_keys=ON");
        }
        return sql.connection();
    }

    public <T> CompletableFuture<T> submit(SqlFunction<T> fn) {
        CompletableFuture<T> f = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    f.complete(fn.apply(conn()));
                } catch (Throwable t) {
                    logger.log(Level.WARNING, clre20.aetherMart.config.ConsoleText.t("db-error"), t);
                    if (sql != null) {
                        sql.markSuspect();
                    }
                    f.completeExceptionally(t);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            f.completeExceptionally(e);
        }
        return f;
    }

    public void execute(SqlAction action) {
        submit(c -> {
            action.run(c);
            return null;
        });
    }

    /** 交易：全部成功才寫入。 */
    public CompletableFuture<Void> transaction(SqlAction action) {
        return submit(c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                action.run(c);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            return null;
        });
    }

    /** 等待結果（只在啟動與關閉時使用）。 */
    public <T> T call(SqlFunction<T> fn, int timeoutSeconds) throws Exception {
        try {
            return submit(fn).get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ex ? ex : e;
        }
    }

    /** 等待佇列中的寫入完成後關閉。 */
    public void close() {
        try {
            submit(c -> {
                sql.close();
                return null;
            }).get(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            logger.log(Level.WARNING, clre20.aetherMart.config.ConsoleText.t("db-close-failed"), e);
        }
        executor.shutdown();
        try {
            executor.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
