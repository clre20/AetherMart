package clre20.aetherMart.discord.link;

import clre20.aetherMart.discord.SendOutcome;
import clre20.discordLink.api.SendResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResultCallsTest {

    private static SendResult fail(SendResult.Reason r, int code) {
        return new SendResult(false, r, "detail", code, "raw", null);
    }

    @Test
    void successIsSent() {
        assertEquals(SendOutcome.Kind.SENT, ResultCalls.map(new SendResult(true, SendResult.Reason.SUCCESS, "", 0, "", "1")).kind());
    }

    @Test
    void permanentFailuresAreDropped() {
        for (SendResult.Reason r : new SendResult.Reason[]{SendResult.Reason.DM_BLOCKED, SendResult.Reason.USER_NOT_FOUND,
                SendResult.Reason.NOT_LINKED, SendResult.Reason.INVALID_CHANNEL_ID, SendResult.Reason.CHANNEL_NOT_FOUND,
                SendResult.Reason.MISSING_PERMISSIONS, SendResult.Reason.INVALID_MESSAGE}) {
            assertEquals(SendOutcome.Kind.DROP, ResultCalls.map(fail(r, 0)).kind(), r.name());
        }
    }

    @Test
    void transientFailuresAreRetried() {
        for (SendResult.Reason r : new SendResult.Reason[]{SendResult.Reason.BOT_NOT_READY, SendResult.Reason.RATE_LIMITED,
                SendResult.Reason.DISCORD_ERROR, SendResult.Reason.INTERNAL_ERROR, SendResult.Reason.DATABASE_UNAVAILABLE,
                SendResult.Reason.PLUGIN_DISABLED}) {
            assertEquals(SendOutcome.Kind.RETRY, ResultCalls.map(fail(r, 0)).kind(), r.name());
        }
    }

    @Test
    void fileTooLarge() {
        assertEquals(SendOutcome.Kind.TOO_LARGE, ResultCalls.map(fail(SendResult.Reason.FILE_TOO_LARGE, 40005)).kind());
    }

    @Test
    void reasonCarriesCodeAndMessage() {
        String why = ResultCalls.map(fail(SendResult.Reason.DM_BLOCKED, 50007)).reason();
        assertTrue(why.startsWith("DM_BLOCKED (50007)"), why);
        assertTrue(why.contains("detail"), why);
    }

    @Test
    void nullResultIsRetried() {
        assertEquals(SendOutcome.Kind.RETRY, ResultCalls.map(null).kind());
    }
}
