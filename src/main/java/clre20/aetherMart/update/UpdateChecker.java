package clre20.aetherMart.update;

import java.util.concurrent.CompletableFuture;

/**
 * GitHub Releases 版本檢查：讀 github.com/&lt;repo&gt;/releases/latest 的轉址（不受 API 每小時 60 次限制），
 * 查詢時才用一條虛擬執行緒，沒有常駐執行緒；結果快取 10 分鐘（失敗 1 分鐘），沒有定時輪詢。
 * 標籤的 v 前綴會去掉再逐段比數字。
 */
public final class UpdateChecker {

    public enum State { LATEST, OUTDATED, DEVELOPMENT, NO_RELEASE, FAILED }

    public record Result(State state, String current, String latest, String url, String error) {
    }

    private static final String REPO = "clre20/AetherMart";
    private static final String RELEASES_URL = "https://github.com/" + REPO + "/releases";
    private static final long CACHE_MS = 10 * 60_000L;
    private static final long FAIL_CACHE_MS = 60_000L;

    private final String current;
    private volatile Result cached;
    private volatile long cachedAt;
    private CompletableFuture<Result> inflight;

    public UpdateChecker(String current) {
        this.current = current;
    }

    public Result cached() {
        return cached;
    }

    public synchronized CompletableFuture<Result> check() {
        Result c = cached;
        long age = System.currentTimeMillis() - cachedAt;
        if (c != null && age < (c.state() == State.FAILED ? FAIL_CACHE_MS : CACHE_MS)) {
            return CompletableFuture.completedFuture(c);
        }
        if (inflight != null && !inflight.isDone()) {
            return inflight;
        }
        inflight = UpdateLookup.latest(REPO, "AetherMart/" + current).handle(this::toResult).thenApply(r -> {
            cached = r;
            cachedAt = System.currentTimeMillis();
            return r;
        });
        return inflight;
    }

    private Result toResult(String latest, Throwable err) {
        if (err != null) {
            Throwable c = err.getCause() != null ? err.getCause() : err;
            return new Result(State.FAILED, current, null, null, c.getClass().getSimpleName());
        }
        if (latest == null || latest.isBlank()) {
            return new Result(State.NO_RELEASE, current, null, null, null);
        }
        int cmp = UpdateLookup.compare(current, latest);
        State st = cmp < 0 ? State.OUTDATED : cmp > 0 ? State.DEVELOPMENT : State.LATEST;
        return new Result(st, current, latest, RELEASES_URL + "/tag/v" + latest, null);
    }

    static String strip(String v) {
        String s = v.trim();
        return s.startsWith("v") || s.startsWith("V") ? s.substring(1) : s;
    }

    /** 逐段比數字；非數字部分視為 0。 */
    public static int compare(String a, String b) {
        String[] x = a.split("[.-]");
        String[] y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0;
            int q = i < y.length ? num(y[i]) : 0;
            if (p != q) {
                return Integer.compare(p, q);
            }
        }
        return 0;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D.*$", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void shutdown() {
        // 無常駐線程，不需關閉
    }
}
