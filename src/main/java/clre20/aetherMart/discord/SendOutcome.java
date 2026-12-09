package clre20.aetherMart.discord;

/**
 * 一次發送的結果，決定佇列要怎麼處理這則通知。
 *
 * @param kind   SENT 已送出；DROP 不會成功，直接放棄；RETRY 稍後再試；TOO_LARGE 附件太大
 * @param reason 給紀錄看的原因
 */
public record SendOutcome(Kind kind, String reason) {

    public enum Kind {
        SENT, DROP, RETRY, TOO_LARGE
    }

    private static final SendOutcome SENT = new SendOutcome(Kind.SENT, "");

    public static SendOutcome sent() {
        return SENT;
    }

    public static SendOutcome drop(String reason) {
        return new SendOutcome(Kind.DROP, reason);
    }

    public static SendOutcome retry(String reason) {
        return new SendOutcome(Kind.RETRY, reason);
    }

    public static SendOutcome tooLarge(String reason) {
        return new SendOutcome(Kind.TOO_LARGE, reason);
    }

    public boolean ok() {
        return kind == Kind.SENT;
    }
}
