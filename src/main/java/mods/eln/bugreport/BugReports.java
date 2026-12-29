package mods.eln.bugreport;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import mods.eln.Eln;
import mods.eln.api.Meters;
import mods.eln.i18n.I18N;
import mods.eln.misc.Utils;
import mods.eln.network.BuildInfo;
import mods.eln.node.voxel.SightLine;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;

/**
 * /eln bugreport [what went wrong] (anyone; Baughn 2026-12-29): gathers what a maintainer needs about EA's machines
 * around the block looked at (Collector), saves it in eln-bugreports, and offers to upload it (Upload, format v1 of the
 * bugcatcher service). Nothing leaves the server before its player presses Send. Limits (Limits) keep a player from
 * loading the server or using up the service's allowance, which all players of a server share.
 */
public final class BugReports {
    private BugReports() {
    }

    public static final String DEFAULT_URL = "https://bugs.brage.info/v1/report/eln";
    static final String FOLDER = "eln-bugreports";
    private static final String ISSUES = "https://github.com/Electrical-Age/ElectricalAge/issues/new";
    private static final int MAX_SAID = 500;
    /** The console and command blocks, for the limits. */
    private static final UUID NOBODY = new UUID(0, 0);

    /** Config bugreport.upload and bugreport.url. */
    public static volatile boolean upload = true;
    public static volatile String url = DEFAULT_URL;

    /** A finished report waiting for its player's answer. */
    record Pending(byte[] zip, String file) {
    }

    private static Limits<Pending> limits = new Limits<>();
    private static Collector collecting;
    private static CommandSourceStack asker;
    private static UUID askerId;
    private static boolean packing;

    public static void register() {
        ErrorLog.install();
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> e.getDispatcher().register(Commands.literal("eln")
            .then(Commands.literal("bugreport").executes(c -> start(c, ""))
                .then(Commands.argument("what went wrong", StringArgumentType.greedyString())
                    .executes(c -> start(c, StringArgumentType.getString(c, "what went wrong")))))
            .then(Commands.literal("bugreport-send").then(Commands.argument("report", StringArgumentType.word())
                .executes(c -> send(c.getSource(), StringArgumentType.getString(c, "report")))))
            .then(Commands.literal("bugreport-cancel").then(Commands.argument("report", StringArgumentType.word())
                .executes(c -> cancel(c.getSource(), StringArgumentType.getString(c, "report")))))));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, e -> {
            limits = new Limits<>();
            collecting = null;
            asker = null;
            packing = false;
        });
    }

    static String version() {
        return ModList.get().getModContainerById(Eln.MODID).map(m -> m.getModInfo().getVersion().toString()).orElse("unknown");
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private static UUID id(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        return p == null ? NOBODY : p.getUUID();
    }

    private static int start(CommandContext<CommandSourceStack> c, String said) {
        CommandSourceStack src = c.getSource();
        if (collecting != null || packing) return fail(src, I18N.tr("Another bug report is being collected; try again in a few seconds."));
        long wait = limits.collect(id(src), now());
        if (wait > 0) return fail(src, I18N.tr("Please wait %1$ before making another bug report.", duration(wait)));
        BlockPos from = BlockPos.containing(src.getPosition());
        collecting = new Collector(new Collector.Request(src.getLevel(), anchor(src, from), from, said(said)));
        asker = src;
        askerId = id(src);
        tell(src, Component.literal(I18N.tr("Collecting Electrical Age bug report...")));
        return 1;
    }

    /** The block a player looks at (a multiblock's part stands for its machine), else where they are. */
    private static BlockPos anchor(CommandSourceStack src, BlockPos from) {
        ServerPlayer p = src.getPlayer();
        if (p == null || !(SightLine.pick(p, 24) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return from;
        var machine = src.getLevel().getBlockState(hit.getBlockPos()).getBlock() instanceof mods.eln.ghost.GhostBlock
            ? mods.eln.ghost.GhostBlock.owner(src.getLevel(), hit.getBlockPos()) : null;
        return machine == null ? hit.getBlockPos() : machine.node.coordonate.pos();
    }

    /** What the player wrote, as one line of bounded length. */
    static String said(String s) {
        s = s.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").strip();
        return s.length() <= MAX_SAID ? s : s.substring(0, MAX_SAID);
    }

    private static void tick() {
        if (collecting == null || !collecting.tick()) return;
        Collector done = collecting;
        CommandSourceStack src = asker;
        UUID who = askerId;
        collecting = null;
        asker = null;
        packing = true;
        Path dir = src.getServer().getServerDirectory().resolve(FOLDER);
        String name = "eln-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.now()) + "-" + token().substring(0, 6) + ".zip";
        background(() -> {
            byte[] zip = null;
            Path file = null;
            try {
                zip = ReportZip.pack(done.files(), ReportZip.MAX_ZIP);
                file = ReportZip.keep(dir, name, zip);
                Eln.LOG.info("bug report {} saved: {} bytes, sha256 {}", name, zip.length, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip)));
            } catch (Exception | StackOverflowError e) {
                Eln.LOG.warn("bug report: could not save it", e);
            }
            byte[] z = zip;
            Path f = file;
            src.getServer().execute(() -> {
                packing = false;
                if (f == null) fail(src, I18N.tr("Bug report failed: could not save the report."));
                else offer(src, who, z, f);
            });
        });
    }

    private static void offer(CommandSourceStack src, UUID who, byte[] zip, Path file) {
        String shown = trusted(src) ? file.toAbsolutePath().normalize().toString() : FOLDER + "/" + file.getFileName();
        URI to = upload ? Upload.address(url) : null;
        if (to == null) {
            if (upload) Eln.LOG.warn("bugreport.url is not an https address: bug reports are only saved");
            tell(src, Component.literal(trusted(src) ? I18N.tr("Bug report saved to %1$ (automatic upload is off).", shown)
                : I18N.tr("Bug report saved on the server as %1$ (automatic upload is off).", shown)));
            return;
        }
        String token = token();
        limits.offer(token, who, new Pending(zip, shown), now());
        tell(src, Component.literal(I18N.tr("Bug report ready (%1$): nearby machines, their coordinates, pipe and power networks, recent solver logs, and the mod list (no computer files, passwords or chat).", Meters.of(zip.length, "B"))));
        tell(src, Component.literal(url.equals(DEFAULT_URL)
            ? I18N.tr("Uploads to %1$. Only Baughn and the mod's maintainers (including AI agents) can read it; deleted within 180 days.", to.getHost())
            : I18N.tr("Uploads to %1$ (set by this server).", to.getHost())));
        tell(src, button(I18N.tr("Send"), ChatFormatting.GREEN, "/eln bugreport-send " + token).append("  ")
            .append(button(I18N.tr("Cancel"), ChatFormatting.GRAY, "/eln bugreport-cancel " + token)));
    }

    private static MutableComponent button(String text, ChatFormatting colour, String command) {
        return Component.literal("[" + text + "]").withStyle(s -> s.withColor(colour).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static int cancel(CommandSourceStack src, String token) {
        if (limits.take(token, id(src), now()) == null) return expired(src);
        tell(src, Component.literal(I18N.tr("Bug report cancelled.")));
        return 1;
    }

    private static int expired(CommandSourceStack src) {
        return fail(src, I18N.tr("That bug report has expired. Run /eln bugreport again to make a new one."));
    }

    private static int send(CommandSourceStack src, String token) {
        UUID who = id(src);
        if (!limits.has(token, who, now())) return expired(src);
        URI to = upload ? Upload.address(url) : null;
        if (to == null) return expired(src);   // (switched off meanwhile)
        long wait = limits.upload(who, now());
        if (wait > 0) return fail(src, I18N.tr("Too many bug reports were sent recently; please wait %1$ before uploading another.", duration(wait)));
        Pending p = limits.take(token, who, now());
        tell(src, Component.literal(I18N.tr("Uploading...")));
        background(() -> {
            Upload.Result r = Upload.send(to, p.zip, version(), BuildInfo.COMMIT, Duration.ofMinutes(5));
            Eln.LOG.info("bug report upload: status {}, id {}", r.status(), r.id());
            src.getServer().execute(() -> {
                limits.uploaded(who, now(), r.id() != null);
                if (r.id() != null) sent(src, r.id());
                else fail(src, trusted(src) ? I18N.tr("Upload failed (%1$). Saved to %2$.", why(r, to), p.file)
                    : I18N.tr("Upload failed (%1$). Saved on the server as %2$; ask a server admin for the file.", why(r, to), p.file));
            });
        });
        return 1;
    }

    private static void sent(CommandSourceStack src, String id) {
        MutableComponent code = Component.literal(id).withStyle(s -> s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.CopyToClipboard(id))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(I18N.tr("Click to copy %1$", id)))));
        MutableComponent issue = Component.literal("[" + I18N.tr("Open GitHub issue") + "]").withStyle(s -> s.withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(issue(id)))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(I18N.tr("Open a pre-filled bug report on GitHub")))));
        tell(src, Component.literal(I18N.tr("Bug report sent as")).append(" ").append(code).append("  ").append(issue));
    }

    /** A new issue with the report's ID and the versions; what went wrong is for the player to write. */
    static URI issue(String id) {
        String body = "Bug report: " + id + "\nElectrical Age " + version() + " (" + BuildInfo.COMMIT + ")\n\nWhat went wrong:\n";
        return URI.create(ISSUES + "?title=" + encode("[" + id + "] ") + "&body=" + encode(body));
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String why(Upload.Result r, URI to) {
        return switch (r.status()) {
            case 0, 408 -> I18N.tr("could not reach %1$", to.getHost());
            case 413 -> I18N.tr("report too large");
            case 429 -> r.retryAfter() > 0 ? I18N.tr("rate limit reached; try again in %1$", duration(r.retryAfter() * 1000)) : I18N.tr("rate limit reached; try again later");
            case 503 -> I18N.tr("report server is busy");
            case 507 -> I18N.tr("report server storage is full");
            default -> I18N.tr("server error %1$", r.status());
        };
    }

    /** May this one see where on the server's disk a file is? The console, ops, and a single player. */
    private static boolean trusted(CommandSourceStack src) {
        return src.getServer().isSingleplayer() || src.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    private static String duration(long ms) {
        return Utils.plotTime((ms + 999) / 1000);
    }

    private static String token() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private static void background(Runnable r) {
        Thread.ofPlatform().daemon().name("eln-bugreport").start(r);
    }

    private static void tell(CommandSourceStack src, Component c) {
        src.sendSuccess(() -> c, false);
    }

    private static int fail(CommandSourceStack src, String s) {
        src.sendFailure(Component.literal(s));
        return 0;
    }
}
