package com.pixel.player.desktop;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.pixel.player.desktop.engine.NativeBridge;
import com.pixel.player.desktop.engine.NativeStream;
import com.pixel.player.desktop.server.KeychainBridge;
import com.pixel.player.desktop.server.NativeHttp;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.zip.GZIPOutputStream;

/**
 * Asks the library for what it does through the system, on the real one: native/build.sh systems.
 * With a folder for pictures it changes settings of the desktop and opens the dialogs instead, which
 * it answers with the keyboard. Only a machine of GitHub
 * plays through its sound devices: on any other one somebody would hear it.
 */
public class Systems {
    private static final boolean IS_WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static final boolean IS_LINUX = System.getProperty("os.name").equals("Linux");
    /** Never a Mac: those belong to somebody. CI alone says nothing, many shells set it. */
    private static final boolean IS_CI = System.getenv("GITHUB_ACTIONS") != null && (IS_WINDOWS || IS_LINUX);
    private static int failures = 0;

    interface Step {
        Object run() throws Exception;
    }

    private static void step(String name, Step step) {
        String result;
        try {
            result = "ok    " + name + ": " + step.run();
        } catch (Throwable e) {
            failures++;
            result = "FAIL  " + name + ": " + e;
        }
        System.out.println(result);
    }

    private static void check(boolean isGood, Object found) {
        if (!isGood) throw new IllegalStateException("found " + found);
    }

    private static byte[] utf8(String text) {
        return text.getBytes(UTF_8);
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, UTF_8);
    }

    private static String text(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.getInt()];
        buffer.get(bytes);
        return text(bytes);
    }

    private static ByteBuffer reader(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    // HTTP.

    private record Answer(int error, int status, Map<String, String> headers, byte[] body) {
        @Override
        public String toString() {
            return "error " + error + " status " + status + " " + (body == null ? "" : body.length > 200 ? body.length + " bytes" : text(body));
        }
    }

    private static Answer read(byte[] bytes) {
        ByteBuffer buffer = reader(bytes);
        int error = buffer.getInt();
        if (error != 0) return new Answer(error, 0, Map.of(), null);
        int status = buffer.getInt();
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = buffer.getInt(); i > 0; i--) headers.put(text(buffer), text(buffer));
        byte[] body = new byte[buffer.getInt()];
        buffer.get(body);
        return new Answer(error, status, headers, body);
    }

    private static long call(String method, String url, Map<String, String> headers, String body, int timeout) {
        StringBuilder all = new StringBuilder();
        headers.forEach((name, value) -> all.append(name).append('\0').append(value).append('\0'));
        return NativeHttp.newCall(utf8(method), utf8(url), utf8(all.toString()), body == null ? null : utf8(body), timeout);
    }

    private static Answer send(String method, String url, Map<String, String> headers, String body, int timeout) {
        return read(NativeHttp.execute(call(method, url, headers, body, timeout), 64L << 20));
    }

    private static Answer get(String url) {
        return send("GET", url, Map.of(), null, 20);
    }

    private static final byte[] LARGE = new byte[20_000_000];

    /** Leaves the connection to the next request. */
    private static void reply(HttpExchange exchange, int status, byte[] body) throws Exception {
        exchange.sendResponseHeaders(status, body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static void answer(HttpExchange exchange) throws Exception {
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getRawQuery();
        byte[] sent = exchange.getRequestBody().readAllBytes();
        if (path.matches("/\\d+")) {
            exchange.getResponseHeaders().add("Location", query);
            reply(exchange, Integer.parseInt(path.substring(1)), utf8("moved"));
        } else if (path.equals("/loop")) {
            exchange.getResponseHeaders().add("Location", "loop");
            reply(exchange, 302, utf8("moved"));
        } else if (path.equals("/large")) {
            reply(exchange, 200, LARGE);
        } else if (path.equals("/short")) {
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write(new byte[100]);
            exchange.getResponseBody().flush();
        } else if (path.equals("/silence")) {
            Thread.sleep(20_000);
        } else if (path.equals("/packed") && String.valueOf(exchange.getRequestHeaders().getFirst("Accept-Encoding")).contains("gzip")) {
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            try (GZIPOutputStream out = new GZIPOutputStream(packed)) {
                out.write(utf8("unpacked"));
            }
            exchange.getResponseHeaders().add("Content-Encoding", "gzip");
            reply(exchange, 200, packed.toByteArray());
        } else {
            exchange.getResponseHeaders().add("X-Twice", "1");
            exchange.getResponseHeaders().add("X-Twice", "2");
            reply(exchange, 200, utf8(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Authorization") + " " +
                exchange.getRequestHeaders().getFirst("X-Other") + " " + text(sent) + " " + exchange.getRequestHeaders().getFirst("User-Agent")));
        }
    }

    private static String serve() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task);
            thread.setDaemon(true);
            return thread;
        }));
        server.createContext("/", exchange -> {
            try (exchange) {
                answer(exchange);
            } catch (Exception e) {
                // The client went away.
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void http() throws Exception {
        for (int i = 0; i < LARGE.length; i++) LARGE[i] = (byte) (i * 31 + (i >> 8));
        String one = serve(), two = serve();
        Map<String, String> login = Map.of("Authorization", "Token", "X-Other", "é");
        step("http, a request", () -> {
            Answer answer = send("POST", one + "/echo?a=%C5%9F", login, "ş 1", 20);
            check(answer.status == 200 && text(answer.body).startsWith("POST /echo?a=%C5%9F Token") && text(answer.body).contains("ş 1 PixelPlayer ("), answer);
            check("1, 2".equals(answer.headers.get("x-twice")), answer.headers);
            return answer;
        });
        step("http, redirects", () -> {
            List<String> all = new ArrayList<>();
            for (int status : new int[] {301, 302, 303, 307, 308}) {
                Answer same = send("POST", one + "/" + status + "?./echo%3F#part", login, "secret", 20);
                check(text(same.body).startsWith((status == 303 ? "GET" : "POST") + " /echo%3F Token") && text(same.body).contains("secret") == (status != 303), same);
                Answer other = send("GET", one + "/" + status + "?" + two + "/" + status + "%3F" + one + "/echo", login, null, 20);
                Answer hops = send("GET", one + "/" + status + "?" + two + "/echo", login, null, 20);
                check(hops.status == 200 && text(hops.body).startsWith("GET /echo null"), hops);
                Answer kept = send("POST", one + "/" + status + "?" + two + "/echo", login, "secret", 20);
                check(kept.status == status && text(kept.body).equals("moved"), kept);
                all.add(status + ":" + other.status);
            }
            Answer endless = get(one + "/loop");
            check(endless.error == 9, endless);
            return all + " " + endless;
        });
        step("http, an odd header", () -> {
            Answer answer = send("GET", one + "/echo", Map.of("X-Other", "a\r\nAuthorization: b"), null, 20);
            // macOS leaves it out instead.
            check(answer.error == 9 || text(answer.body).startsWith("GET /echo null null"), answer);
            return answer;
        });
        step("http, a packed answer", () -> {
            Answer answer = get(one + "/packed");
            check("unpacked".equals(text(answer.body)), answer);
            return answer;
        });
        step("http, a large answer", () -> {
            long start = System.nanoTime();
            Answer answer = get(one + "/large");
            check(Arrays.equals(answer.body, LARGE), answer);
            Answer small = read(NativeHttp.execute(call("GET", one + "/large", Map.of(), null, 20), 1000));
            check(small.error == 9, small);
            return (System.nanoTime() - start) / 1_000_000 + " ms";
        });
        step("http, problems", () -> {
            check(get(one + "/short").error == 5, get(one + "/short"));
            check(get("http://127.0.0.1:1/").error == 3, get("http://127.0.0.1:1/"));
            check(get("https://nowhere.invalid/").error == 2, get("https://nowhere.invalid/"));
            check(get("no address").error == 7 && get("http://").error == 7, get("no address"));
            long start = System.nanoTime();
            Answer late = send("GET", one + "/silence", Map.of(), null, 1);
            check(late.error == 4, late);
            return "a time of 1 s took " + (System.nanoTime() - start) / 1_000_000 + " ms";
        });
        step("http, cancelling", () -> {
            long call = call("GET", one + "/silence", Map.of(), null, 20);
            CompletableFuture<Answer> answer = CompletableFuture.supplyAsync(() -> read(NativeHttp.execute(call, 1000)));
            Thread.sleep(200);
            long start = System.nanoTime();
            NativeHttp.cancel(call);
            check(answer.get().error == 8, answer.get());
            return (System.nanoTime() - start) / 1_000_000 + " ms";
        });
        step("http, many at once", () -> {
            List<CompletableFuture<Answer>> all = new ArrayList<>();
            var pool = Executors.newFixedThreadPool(40);
            for (int i = 0; i < 400; i++) {
                String path = "/echo?" + i;
                all.add(CompletableFuture.supplyAsync(() -> get(one + path), pool));
            }
            for (int i = 0; i < all.size(); i++) check(text(all.get(i).get().body).startsWith("GET /echo?" + i + " "), all.get(i).get());
            pool.shutdown();
            return all.size();
        });
        step("https with the certificates of the system", () -> {
            Answer answer = get("https://example.com/");
            check(answer.status == 200, answer);
            Answer bad = get("https://self-signed.badssl.com/");
            check(bad.error == 6, bad);
            return answer + ", a certificate of its own: " + bad;
        });
    }

    // Files.

    private static void files(Path songs) throws Exception {
        Path folder = Files.createTempDirectory("pixelplayer systems ş");
        String server = serve();
        String slash = IS_WINDOWS ? "\\" : "/";
        Path deep = folder;
        while (deep.toString().length() < 300) deep = deep.resolve("a long folder with an é and a 🎵 in it");
        Path last = deep;
        step("files with long names and letters of all kinds", () -> {
            Files.createDirectories(last);
            Path song = Files.copy(songs.resolve("a.flac"), last.resolve("söng 🎵.flac"));
            check(NativeBridge.probe(utf8(song.toString())) != null, song);
            check(NativeBridge.probe(utf8(song.toString().replace('\\', '/'))) != null, song);
            check(NativeBridge.probe(utf8(song + "x")) == null, "something that is not there");
            return song.toString().length() + " letters";
        });
        step("a song that is renamed and deleted while it loads and plays", () -> {
            Path part = last.resolve("loading.part"), done = last.resolve("done.flac");
            long stream = NativeStream.open(utf8(part.toString()), 0, 1L << 30, 1L << 20, 10_000);
            long engine = NativeBridge.open(true);
            NativeStream.provide(stream, utf8("GET"), utf8(server + "/large"), new byte[0], null);
            NativeStream.load(stream, true);
            ByteBuffer state;
            do {
                state = reader(NativeStream.await(stream, 0, LARGE.length, 500));
            } while (state.getInt(0) == 0);
            check(state.getInt(0) == 1 && Files.size(part) == LARGE.length, state.getInt(0) + " " + state.getInt(20));
            Files.writeString(done, "an old one");
            Files.move(part, done, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            check(Arrays.equals(Files.readAllBytes(done), LARGE), "other bytes");
            NativeStream.close(stream);

            Path song = Files.copy(songs.resolve("a.flac"), last.resolve("plays.flac")), other = last.resolve("other.flac");
            NativeBridge.play(engine, 1, utf8(song.toString()), 0, 0, 0, 0, false);
            Thread.sleep(500);
            Files.move(song, other, StandardCopyOption.ATOMIC_MOVE);
            Files.copy(songs.resolve("a.flac"), song);
            String replaced = "was replaced";
            try {
                Files.move(song, other, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AccessDeniedException e) {
                // Windows lets nobody put another file in the place of an open one.
                check(IS_WINDOWS, e);
                replaced = "was not replaced";
            }
            Files.delete(other);
            check(!Files.exists(other), "a deleted file");
            Thread.sleep(500);
            long position = NativeBridge.position(engine);
            check(position > 500, position);
            NativeBridge.close(engine);
            NativeBridge.free(engine);
            return "at " + position + " ms, a playing song " + replaced;
        });
    }

    // Sound.

    private static String devices(long engine) {
        ByteBuffer buffer = reader(NativeBridge.devices(engine));
        StringBuilder all = new StringBuilder();
        for (int i = buffer.getInt(); i > 0; i--) {
            String id = text(buffer), name = text(buffer);
            all.append(buffer.getInt() != 0 ? "*" : "").append(name).append(" (").append(id).append(") ");
        }
        return all.toString();
    }

    private static String events(long engine) {
        String[] names = {"started", "playing", "ended", "failed", "device", "loading"};
        StringBuilder all = new StringBuilder();
        for (byte[] bytes; (bytes = NativeBridge.nextEvent(engine, false)) != null;) {
            ByteBuffer event = reader(bytes);
            all.append(names[event.getInt()]);
            event.getLong();
            event.getLong();
            all.append("=").append(event.getInt());
            text(event);
            if (event.getInt() != 0) all.append("(").append(text(event)).append(")");
            all.append(" ");
        }
        return all.toString();
    }

    private static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = text(process.getInputStream().readAllBytes()).trim();
        check(process.waitFor() == 0, String.join(" ", command) + ": " + output);
        return output;
    }

    /**
     * Where the song is a second after it goes on from [from]. A device without hardware can take two
     * seconds until it asks for anything.
     */
    private static long second(long engine, long from) throws Exception {
        long start = System.nanoTime(), position;
        while ((position = NativeBridge.position(engine)) < from + 50) {
            check(position >= from - 50 && System.nanoTime() - start < 4_000_000_000L, position + " ms after " + from);
            Thread.sleep(5);
        }
        Thread.sleep(1_000);
        long later = NativeBridge.position(engine);
        check(later > position + 800 && later < position + 1_200, later + " ms a second after " + position);
        return later;
    }

    private static void sound(Path songs) {
        step("sound", () -> {
            long engine = NativeBridge.open(!IS_CI);
            String before = devices(engine);
            if (before.isEmpty()) return "no device";
            NativeBridge.play(engine, 1, utf8(songs.resolve("g.flac").toString()), 0, 0, 0, 0, false);
            long position = second(engine, 0);
            String result = before + "at " + position + " ms, " + events(engine);
            if (IS_LINUX && IS_CI) {
                String module = run("pactl", "load-module", "module-null-sink", "sink_name=headphones", "sink_properties=device.description=Headphones", "rate=96000");
                run("pactl", "set-default-sink", "headphones");
                long moved = second(engine, NativeBridge.position(engine));
                String plugged = events(engine);
                check(plugged.contains("headphones"), plugged + run("pactl", "list", "short", "sink-inputs"));
                run("pactl", "unload-module", module);
                long back = second(engine, NativeBridge.position(engine));
                String unplugged = events(engine);
                check(!devices(engine).contains("headphones") && unplugged.contains("device"), unplugged);
                result += "| plugged in: at " + moved + ", " + plugged + "| taken out: at " + back + ", " + unplugged;
            }
            NativeBridge.close(engine);
            NativeBridge.free(engine);
            return result;
        });
    }

    // Everything else.

    private static void secrets() {
        byte[] service = utf8("com.pixel.player.desktop.test"), a = utf8("test-a"), b = utf8("test-ş é"), label = utf8("PixelPlayer test");
        step("secrets", () -> {
            check(KeychainBridge.load(service, a) == null, "an old one");
            int error = KeychainBridge.store(service, a, label, utf8("päss wörd 🎵"));
            check(error == 0, "error " + error);
            check(KeychainBridge.store(service, b, label, utf8("other")) == 0, "an error");
            check("päss wörd 🎵".equals(text(KeychainBridge.load(service, a))), text(KeychainBridge.load(service, a)));
            check(KeychainBridge.store(service, a, label, utf8("changed")) == 0, "an error");
            check("changed".equals(text(KeychainBridge.load(service, a))), text(KeychainBridge.load(service, a)));
            check(KeychainBridge.remove(service, a) == 0 && KeychainBridge.remove(service, a) == 0, "an error");
            check(KeychainBridge.load(service, a) == null && "other".equals(text(KeychainBridge.load(service, b))), "the wrong one");
            int tooLong = KeychainBridge.store(service, a, label, new byte[2561]);
            check(KeychainBridge.remove(service, a) == 0 && KeychainBridge.remove(service, b) == 0, "an error");
            return "2561 bytes give error " + tooLong;
        });
    }

    private static void system() {
        step("languages", () -> text(SystemBridge.languages()).replace('\n', ' '));
        step("reduced motion", () -> SystemBridge.isMotionReduced());
        step("time of day", () -> {
            StringBuilder all = new StringBuilder();
            for (String tag : "id cs de en es fr it nb pt-BR sk vi tr ru ar ko zh-CN".split(" ")) all.append(text(SystemBridge.timeOfDay(1_798_900_800_000L, utf8(tag)))).append(" | ");
            return all;
        });
        if (IS_WINDOWS || IS_LINUX) step("heap", () -> {
            long bytes = Graphics.heapBytes();
            check(bytes > 100_000, bytes);
            return bytes;
        });
    }

    /** Settings that only a machine may change that nobody else uses. */
    private static void settings() throws Exception {
        HttpServer proxy = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        proxy.createContext("/", exchange -> {
            try (exchange) {
                reply(exchange, 200, utf8("the proxy got " + exchange.getRequestURI()));
            } catch (Exception e) {
                // The client went away.
            }
        });
        proxy.start();
        String port = String.valueOf(proxy.getAddress().getPort());
        String internet = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings";
        step("the proxy of the settings", () -> {
            if (IS_WINDOWS) {
                run("reg", "add", internet, "/v", "ProxyServer", "/d", "127.0.0.1:" + port, "/f");
                run("reg", "add", internet, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f");
            } else {
                run("gsettings", "set", "org.gnome.system.proxy.http", "host", "127.0.0.1");
                run("gsettings", "set", "org.gnome.system.proxy.http", "port", port);
                run("gsettings", "set", "org.gnome.system.proxy", "mode", "manual");
            }
            Thread.sleep(500);
            Answer answer = get("http://music.invalid/song?1");
            check("the proxy got http://music.invalid/song?1".equals(text(answer.body)), answer);
            if (IS_WINDOWS) {
                run("reg", "add", internet, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f");
            } else {
                run("gsettings", "set", "org.gnome.system.proxy", "mode", "none");
            }
            return answer;
        });
        step("12 hours and no animations", () -> {
            if (IS_WINDOWS) {
                run("powershell", "-Command", "Set-ItemProperty 'HKCU:\\Control Panel\\International' sShortTime 'h:mm tt'");
            } else {
                run("gsettings", "set", "org.gnome.desktop.interface", "clock-format", "12h");
                run("gsettings", "set", "org.gnome.desktop.interface", "enable-animations", "false");
            }
            String time = text(SystemBridge.timeOfDay(1_798_900_800_000L, utf8("en")));
            check(time.endsWith("AM") || time.endsWith("PM"), time);
            check(IS_WINDOWS || SystemBridge.isMotionReduced(), "animations");
            return time;
        });
    }

    private static void dialogs(Path folder) throws Exception {
        System.setProperty("java.awt.headless", "false");
        var robot = new java.awt.Robot();
        robot.setAutoDelay(30);
        Files.writeString(folder.resolve("list.m3u8"), "#EXTM3U");
        Map<String, Callable<byte[]>> all = new LinkedHashMap<>();
        all.put("folder", () -> SystemBridge.chooseFolder(utf8("Choose a music folder ş")));
        all.put("playlist", () -> SystemBridge.choosePlaylist(utf8("Import a playlist")));
        all.put("target", () -> SystemBridge.choosePlaylistTarget(utf8("Söng.m3u8")));
        for (var dialog : all.entrySet()) {
            step("dialog for a " + dialog.getKey(), () -> {
                CompletableFuture<byte[]> path = CompletableFuture.supplyAsync(() -> {
                    try {
                        return dialog.getValue().call();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
                Thread.sleep(6_000);
                var screen = new java.awt.Rectangle(java.awt.Toolkit.getDefaultToolkit().getScreenSize());
                javax.imageio.ImageIO.write(robot.createScreenCapture(screen), "png", new File(folder.toFile(), "dialog-" + dialog.getKey() + ".png"));
                boolean wasOpen = !path.isDone();
                for (int tries = 0; !path.isDone() && tries < 10; tries++) {
                    robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
                    robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
                    Thread.sleep(500);
                    if (path.isDone() || tries < 4) continue;
                    robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
                    robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
                    Thread.sleep(500);
                }
                check(wasOpen && path.isDone(), "open: " + wasOpen + ", done: " + path.isDone());
                return text(path.get());
            });
        }
    }

    public static void main(String[] arguments) throws Exception {
        System.load(Path.of(arguments[0]).toAbsolutePath().toString());
        Path songs = Path.of(arguments[1]).toAbsolutePath();
        if (arguments.length > 2 && arguments[2].equals("alsa")) {
            step("sound through ALSA alone", () -> {
                long engine = NativeBridge.open(!IS_CI);
                String devices = devices(engine);
                NativeBridge.play(engine, 1, utf8(songs.resolve("g.flac").toString()), 0, 0, 0, 0, false);
                Thread.sleep(1_000);
                long position = NativeBridge.position(engine);
                String result = devices + "at " + position + " ms, " + events(engine);
                check(devices.contains("*") && position > 0, result);
                NativeBridge.close(engine);
                NativeBridge.free(engine);
                return result;
            });
        } else if (arguments.length > 2) {
            if (!IS_CI) throw new IllegalStateException("It would take the keyboard from whoever works here");
            settings();
            dialogs(Files.createDirectories(Path.of(arguments[2]).toAbsolutePath()));
        } else {
            system();
            http();
            files(songs);
            secrets();
            sound(songs);
        }
        System.out.println(failures == 0 ? "All good" : failures + " failed");
        System.exit(failures == 0 ? 0 : 1);
    }
}
