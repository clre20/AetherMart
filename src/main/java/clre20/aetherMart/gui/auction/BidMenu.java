package clre20.aetherMart.gui.auction;

import clre20.aetherMart.AetherMart;
import clre20.aetherMart.auction.Auction;
import clre20.aetherMart.currency.Currency;
import clre20.aetherMart.currency.CurrencyRegistry;
import clre20.aetherMart.gui.ConfirmMenu;
import clre20.aetherMart.gui.Menu;
import clre20.aetherMart.gui.ResultMenu;
import clre20.aetherMart.gui.Tickable;
import clre20.aetherMart.util.Vars;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 出價：直接出最低價、快速加價（目前最高價 + 金額），或自訂金額。 */
public final class BidMenu extends Menu implements Tickable {

    private final long auctionId;
    private final Menu back;
    private int seenVersion = -1;

    public BidMenu(AetherMart plugin, Player viewer, long auctionId, Menu back) {
        super(plugin, viewer);
        this.auctionId = auctionId;
        this.back = back;
    }

    @Override
    public String getMenuId() {
        return "auction_bid";
    }

    @Override
    protected String titleKey() {
        return "gui.auction.bid-menu.title";
    }

    @Override
    protected Map<String, String> titleVars() {
        return Vars.of("id", auctionId);
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    public void tick() {
        if (seenVersion != plugin.auctions().version()) {
            refresh();
        }
    }

    private void goBack() {
        if (back != null) {
            back.reopen();
        } else {
            new AuctionBrowserMenu(plugin, viewer).open();
        }
    }

    @Override
    protected void build() {
        seenVersion = plugin.auctions().version();
        Auction a = plugin.auctions().get(auctionId);
        Currency c = a == null ? null : plugin.currencies().get(a.currency);
        if (a == null || c == null || a.mode != Auction.Mode.BID || a.phase == Auction.Phase.SETTLING) {
            plugin.messages().send(viewer, "auction.gone");
            goBack();
            return;
        }
        for (int i = 0; i < 27; i++) {
            set(i, plugin.icons().filler());
        }
        Map<String, String> vars = AuctionIcons.vars(plugin, a);
        set(4, AuctionIcons.icon(plugin, a, viewer, null));
        BigDecimal min = plugin.auctions().minNextBid(a);
        set(10, plugin.icons().of(Material.EMERALD, "gui.auction.bid-menu.min", amountVars(a, c, vars, min)), e -> confirm(a, c, min));
        // 快速加價：以目前最高價（沒人出價時是底價）為基準
        BigDecimal base = a.highest() == null ? a.price : a.highest().amount();
        List<BigDecimal> presets = plugin.market().raisePresets;
        for (int i = 0; i < presets.size() && i < 5; i++) {
            BigDecimal amount = c.round(base.add(presets.get(i)));
            Map<String, String> v = Vars.with(amountVars(a, c, vars, amount), "step", c.format(presets.get(i)));
            if (amount.compareTo(min) < 0 || amount.compareTo(plugin.config().maxAmount) > 0) {
                set(11 + i, plugin.icons().of(Material.GRAY_DYE, "gui.auction.bid-menu.raise-low", v));
            } else {
                set(11 + i, plugin.icons().of(Material.GOLD_INGOT, "gui.auction.bid-menu.raise", v), e -> confirm(a, c, amount));
            }
        }
        set(16, plugin.icons().of(Material.WRITABLE_BOOK, "gui.auction.bid-menu.custom", vars), e -> custom(c));
        set(22, plugin.icons().of(Material.OAK_DOOR, "gui.common.back"), e -> goBack());
    }

    private Map<String, String> amountVars(Auction a, Currency c, Map<String, String> vars, BigDecimal amount) {
        BigDecimal tax = plugin.auctions().tax(a, amount);
        return Vars.with(vars, "amount", c.format(amount), "taxamount", c.format(tax), "total", c.format(amount.add(tax)));
    }

    /** 快速出價先確認一次，避免誤點。 */
    private void confirm(Auction a, Currency c, BigDecimal amount) {
        Map<String, String> v = amountVars(a, c, AuctionIcons.vars(plugin, a), amount);
        new ConfirmMenu(plugin, viewer, "gui.auction.confirm-bid", v, AuctionIcons.icon(plugin, a, viewer, null),
                () -> place(amount), this::reopen).open();
    }

    private void custom(Currency c) {
        Auction a = plugin.auctions().get(auctionId);
        if (a == null) {
            goBack();
            return;
        }
        ask("auction.input.bid", Vars.of("id", a.id, "min", c.format(plugin.auctions().minNextBid(a))), text -> {
            BigDecimal amount = CurrencyRegistry.parseAmount(text, c, plugin.config().maxAmount);
            if (amount == null) {
                plugin.messages().send(viewer, "common.bad-amount", Vars.of("decimals", c.decimals()));
                plugin.sounds().fail(viewer);
                reopen();
                return;
            }
            place(amount);
        });
    }

    private void place(BigDecimal amount) {
        Auction a = plugin.auctions().get(auctionId);
        if (a == null) {
            plugin.messages().send(viewer, "auction.gone");
            goBack();
            return;
        }
        Map<String, String> out = new HashMap<>();
        if (!plugin.auctions().bid(viewer, a, amount, out)) {
            plugin.sounds().fail(viewer);
            reopen();
            return;
        }
        new ResultMenu(plugin, viewer, "bid", out, AuctionIcons.icon(plugin, a, viewer, null), this::goBack, false).open();
    }
}
