package clre20.aetherMart.discord;

import clre20.aetherMart.pdf.Receipt;

import java.util.LinkedHashMap;
import java.util.Map;

/** 通知佇列的一筆（存成 JSON，重啟不遺失）。 */
public final class Notice {

    public static final String PERSONAL = "personal";
    public static final String ADMIN = "admin";
    public static final String DAILY = "daily";
    /** 公開頻道（新拍賣上架）。 */
    public static final String MARKET = "market";
    /** 每日收據：一位玩家在 [from, to) 期間的收據合併寄送。 */
    public static final String RECEIPTS = "receipts";

    public transient volatile long id;
    public transient volatile long retryAt;
    /** 已從佇列移除；資料列 id 還沒回來時，等 id 回來再刪。 */
    transient volatile boolean gone;
    /** 分檔寄送時已送出的份數，重試時從這裡接著送。 */
    transient int sentParts;
    /** Discord 回附件太大時改成不附檔重送。 */
    transient boolean noFile;
    public String target;
    public String player;
    public String playerName;
    public int flag;
    public String key;
    public Map<String, String> vars = new LinkedHashMap<>();
    public Receipt receipt;
    /** 每日彙整的 PDF 檔名（reports/ 底下）。 */
    public String file;
    /** 每日收據的期間（毫秒）。 */
    public long from;
    public long to;
    public long created;
    public int attempts;

    /** 尖峰合併時的分組鍵。 */
    String groupKey() {
        return PERSONAL.equals(target) ? "p:" + player : target;
    }
}
