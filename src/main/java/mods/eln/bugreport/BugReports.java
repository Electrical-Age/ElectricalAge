package mods.eln.bugreport;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import mods.eln.Eln;
import mods.eln.api.Meters;
import mods.eln.i18n.I18N;
import mods.eln.misc.Utils;
import mods.eln.network.BuildInfo;
import mods.eln.node.voxel.SightLine;
import mods.eln.sim.fluid.SpikeCapture;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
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
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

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
    record Pending(byte[] zip, String file, URI to, String said) {
    }

    /** One server's state: what comes back from another thread after the server has stopped finds it replaced. */
    private static final class Session {
        final Limits<Pending> limits = new Limits<>();
        /** Everybody who has been on, for Privacy: the log can name them. */
        final Set<String> players = new HashSet<>();
        Collector collecting;
        CommandSourceStack asker;
        UUID askerId;
        /** For a report that is sent as soon as it is packed (sendWith); else null. */
        Linked linked;
        boolean packing;
    }

    /** What became of a report sent with another mod's: its ID, or why there is none. */
    public record Sent(String id, String problem) {
    }

    /** Where a report sent with another mod's goes, and who hears how it went. */
    private record Linked(URI to, Consumer<Sent> then) {
    }

    private static volatile Session now = new Session();

    public static void register() {
        ErrorLog.install();
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> e.getDispatcher().register(Commands.literal("eln")
            .then(Commands.literal("bugreport").executes(c -> start(c, ""))
                .then(Commands.argument("what went wrong", StringArgumentType.greedyString())
                    .executes(c -> start(c, StringArgumentType.getString(c, "what went wrong")))))
            .then(Commands.literal("bugreport-send").executes(c -> send(c.getSource(), now.limits.offered(id(c.getSource())))).then(Commands.argument("report", StringArgumentType.word())
                .executes(c -> send(c.getSource(), StringArgumentType.getString(c, "report")))))
            .then(Commands.literal("bugreport-cancel").executes(c -> cancel(c.getSource(), now.limits.offered(id(c.getSource())))).then(Commands.argument("report", StringArgumentType.word())
                .executes(c -> cancel(c.getSource(), StringArgumentType.getString(c, "report")))))));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> now.players.add(e.getEntity().getGameProfile().name()));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, e -> {
            now = new Session();
            ErrorLog.INSTANCE.clear();
            if (SpikeCapture.SHARED.ring() != null) SpikeCapture.SHARED.ring().clear();
        });
    }

    static String version() {
        return ModList.get().getModContainerById(Eln.MODID).map(m -> m.getModInfo().getVersion().toString()).orElse("unknown");
    }

    private static long ms() {
        return System.nanoTime() / 1_000_000;
    }

    private static UUID id(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        return p == null ? NOBODY : p.getUUID();
    }

    private static int start(CommandContext<CommandSourceStack> c, String said) {
        CommandSourceStack src = c.getSource();
        if (now.collecting != null || now.packing) return fail(src, I18N.tr("Another bug report is being collected; try again in a few seconds."));
        long wait = now.limits.collect(id(src), ms());
        if (wait > 0) return fail(src, I18N.tr("Please wait %1$ before making another bug report.", duration(wait)));
        BlockPos from = BlockPos.containing(src.getPosition());
        now.collecting = new Collector(new Collector.Request(src.getLevel(), anchor(src, from), from, said(said), ""), now.players);
        now.asker = src;
        now.askerId = id(src);
        now.linked = null;
        tell(src, Component.literal(I18N.tr("Collecting Electrical Age bug report...")));
        return 1;
    }

    /**
     * Where EA's part of another mod's report would go (the host, for the player to agree to): null if uploads are off or
     * nothing of EA's is near this place.
     */
    public static String wouldSend(ServerLevel level, BlockPos at) {
        URI to = upload ? Upload.address(url) : null;
        return to != null && new Collector(new Collector.Request(level, at, at, "", ""), Set.of()).anything() ? to.getHost() : null;
    }

    /**
     * Gather and upload EA's part of another mod's report (Stasis's F7), whose player has agreed to both. with: the code
     * both reports hold. The limits are those of /eln bugreport; nothing is said in chat: then hears how it went, on the
     * server thread (never, if the server stops first).
     */
    public static void sendWith(ServerPlayer p, ServerLevel level, BlockPos at, String said, String with, Consumer<Sent> then) {
        Session s = now;
        UUID who = p.getUUID();
        URI to = upload ? Upload.address(url) : null;
        if (to == null) {
            then.accept(new Sent(null, I18N.tr("automatic upload is off")));
            return;
        }
        if (s.collecting != null || s.packing) {
            then.accept(new Sent(null, I18N.tr("another report is being collected")));
            return;
        }
        long wait = s.limits.uploadWait(who, ms());   // (first: a refusal must not use up the turn to gather)
        if (wait == 0) wait = s.limits.collect(who, ms());
        if (wait > 0) {
            then.accept(new Sent(null, I18N.tr("too many reports recently; try again in %1$", duration(wait))));
            return;
        }
        s.limits.upload(who, ms());
        s.collecting = new Collector(new Collector.Request(level, at, p.level() == level ? p.blockPosition() : at, said(said), with), s.players);
        s.asker = p.createCommandSourceStack();
        s.askerId = who;
        s.linked = new Linked(to, then);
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
        Session s = now;
        s.limits.expire(ms());
        if (s.collecting == null || !s.collecting.tick()) return;
        Collector done = s.collecting;
        CommandSourceStack src = s.asker;
        UUID who = s.askerId;
        Linked linked = s.linked;
        s.collecting = null;
        s.linked = null;
        s.asker = null;
        s.packing = true;
        Path dir = src.getServer().getServerDirectory().resolve(FOLDER);
        String name = "eln-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.now()) + "-" + token().substring(0, 6) + ".zip";
        background(() -> {
            byte[] zip = null;
            Path file = null;
            try {
                zip = ReportZip.pack(done.files(), ReportZip.MAX_ZIP);
                file = ReportZip.keep(dir, name, zip);
                Eln.LOG.info("bug report {} saved: {} bytes, sha256 {}", name, zip.length, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip)));
            } catch (Throwable e) {   // (whatever it is, the next report must be possible)
                Eln.LOG.warn("bug report: could not save it", e);
            }
            byte[] z = zip;
            Path f = file;
            back(src, s, () -> {
                s.packing = false;
                if (linked != null) {
                    if (f != null) upload(src, s, who, new Pending(z, shown(src, f), linked.to, done.said()), r ->
                        linked.then.accept(new Sent(r.id(), r.id() != null ? null : why(r, linked.to))));
                    else {
                        s.limits.uploaded(who, ms(), false);
                        linked.then.accept(new Sent(null, I18N.tr("could not save the report")));
                    }
                } else if (f == null) fail(src, I18N.tr("Bug report failed: could not save the report."));
                else offer(src, who, z, f, done.said());
            });
        });
    }

    private static String shown(CommandSourceStack src, Path file) {
        return trusted(src) ? file.toAbsolutePath().normalize().toString() : FOLDER + "/" + file.getFileName();
    }

    private static void offer(CommandSourceStack src, UUID who, byte[] zip, Path file, String said) {
        String shown = shown(src, file);
        URI to = upload ? Upload.address(url) : null;
        if (to == null) {
            if (upload) Eln.LOG.warn("bugreport.url is not an https address: bug reports are only saved");
            tell(src, Component.literal(trusted(src) ? I18N.tr("Bug report saved to %1$ (automatic upload is off).", shown)
                : I18N.tr("Bug report saved on the server as %1$ (automatic upload is off).", shown)));
            return;
        }
        String token = token();
        now.limits.offer(token, who, new Pending(zip, shown, to, said), ms());
        tell(src, Component.literal(I18N.tr("Bug report ready (%1$): nearby machines, their programs, whole networks and coordinates, errors and mods. No computer files, passwords or chat.", Meters.of(zip.length, "B"))));
        tell(src, Component.literal(url.equals(DEFAULT_URL)
            ? I18N.tr("Uploads to %1$ for Baughn and the mod's maintainers, including AI agents. Deleted within 180 days.", to.getHost())
            : I18N.tr("Uploads to %1$ (set by this server).", to.getHost())));
        tell(src, button(I18N.tr("Send"), ChatFormatting.GREEN, "/eln bugreport-send " + token).append("  ")
            .append(button(I18N.tr("Cancel"), ChatFormatting.GRAY, "/eln bugreport-cancel " + token)));
    }

    private static MutableComponent button(String text, ChatFormatting colour, String command) {
        return Component.literal("[" + text + "]").withStyle(s -> s.withColor(colour).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static int cancel(CommandSourceStack src, String token) {
        if (now.limits.take(token, id(src), ms()) == null) return expired(src);
        tell(src, Component.literal(I18N.tr("Bug report cancelled.")));
        return 1;
    }

    private static int expired(CommandSourceStack src) {
        return fail(src, I18N.tr("That bug report has expired. Run /eln bugreport again to make a new one."));
    }

    private static int send(CommandSourceStack src, String token) {
        UUID who = id(src);
        if (!now.limits.has(token, who, ms())) return expired(src);
        if (!upload) return expired(src);   // (switched off meanwhile)
        long wait = now.limits.upload(who, ms());
        if (wait > 0) return fail(src, I18N.tr("Too many bug reports were sent recently; please wait %1$ before uploading another.", duration(wait)));
        Pending p = now.limits.take(token, who, ms());
        tell(src, Component.literal(I18N.tr("Uploading...")));
        upload(src, now, who, p, r -> {
            if (r.id() != null) sent(src, r.id(), p.said);
            else fail(src, trusted(src) ? I18N.tr("Upload failed (%1$). Saved to %2$.", why(r, p.to), p.file)
                : I18N.tr("Upload failed (%1$). Saved on the server as %2$; ask a server admin for the file.", why(r, p.to), p.file));
        });
        return 1;
    }

    /** Send a report whose upload the limits have let begin; then runs on the server thread. */
    private static void upload(CommandSourceStack src, Session s, UUID who, Pending p, Consumer<Upload.Result> then) {
        background(() -> {
            Upload.Result got;
            try {
                got = Upload.send(p.to, p.zip, version(), BuildInfo.COMMIT, Duration.ofMinutes(5));
            } catch (Throwable e) {
                Eln.LOG.warn("bug report upload failed", e);
                got = new Upload.Result(null, 0, 0);
            }
            Upload.Result r = got;
            Eln.LOG.info("bug report {}: upload status {}, id {}", p.file, r.status(), r.id());
            back(src, s, () -> {
                s.limits.uploaded(who, ms(), r.id() != null);
                then.accept(r);
            });
        });
    }

    /** Back on the server thread, if that server still runs (a stopped one would run it right here). */
    private static void back(CommandSourceStack src, Session s, Runnable r) {
        if (now != s || src.getServer().isStopped()) return;
        src.getServer().execute(() -> {
            if (now == s) r.run();
        });
    }

    private static void sent(CommandSourceStack src, String id, String said) {
        MutableComponent code = Component.literal(id).withStyle(s -> s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.CopyToClipboard(id))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(I18N.tr("Click to copy %1$", id)))));
        MutableComponent issue = Component.literal("[" + I18N.tr("Open GitHub issue") + "]").withStyle(s -> s.withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(issue(id, said)))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(I18N.tr("Open a pre-filled bug report on GitHub")))));
        tell(src, Component.literal(I18N.tr("Bug report sent as")).append(" ").append(code).append("  ").append(issue));
    }

    /** A new issue with the report's ID, the versions and what the player wrote; they see it before they post it. */
    static URI issue(String id, String said) {
        String body = "Bug report: " + id + "\nElectrical Age " + version() + " (" + BuildInfo.COMMIT + ")\n\nWhat went wrong:\n" + said;
        return URI.create(ISSUES + "?title=" + encode("[" + id + "] ") + "&body=" + encode(body));
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Why an upload brought no ID, for its player. */
    public static String why(Upload.Result r, URI to) {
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
