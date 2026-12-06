package com.termux.app.wayland;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.Os;

import com.termux.R;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** The compositor process belongs to TermuxService and can run without an Android view. */
public final class WaylandDisplay {
    private static final String WAYLAND_PREFIX = "WAYLAND_DISPLAY=";
    private static final String X11_PREFIX = "DISPLAY=";
    private static final String PROOF_PREFIX = "Server proof: ";
    private static final String CODE_PREFIX = "Connection code: ";
    private static final File SERVER = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH, "termux-wayland");

    private final String id = UUID.randomUUID().toString();
    private final File runtime = new File(TermuxConstants.TERMUX_TMP_PREFIX_DIR_PATH, "tw-" + id);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final Runnable changed;
    private final int number;
    private final String requestedX11;
    private final Runnable startupTimeout = this::onStartupTimeout;

    private Process process;
    private volatile boolean closed;
    private Bridge.Endpoint endpoint;
    private String proof;
    private String socketName;
    private String x11Display;
    private String failure;

    public WaylandDisplay(Context context, int number, int x11Number, Runnable changed) {
        this.context = context.getApplicationContext();
        this.number = number;
        this.requestedX11 = x11Number >= 0 ? ":" + x11Number : null;
        this.changed = changed;
    }

    public static boolean isInstalled() {
        return SERVER.canExecute();
    }

    public static boolean isXwaylandInstalled() {
        return new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH, "Xwayland").canExecute();
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return context.getString(R.string.wayland_tab_title, number);
    }

    public boolean isReady() {
        return endpoint != null;
    }

    public boolean hasFailed() {
        return failure != null;
    }

    public String getFailure() {
        return failure;
    }

    Bridge connect(Bridge.Listener listener) {
        return endpoint == null ? null : new Bridge(endpoint, proof, listener);
    }

    public HashMap<String, String> getEnvironment() {
        if (!isReady()) return null;

        HashMap<String, String> environment = new HashMap<>();
        environment.put("XDG_RUNTIME_DIR", runtime.getAbsolutePath());
        environment.put("WAYLAND_DISPLAY", socketName);
        if (x11Display != null) environment.put("DISPLAY", x11Display);
        return environment;
    }

    public String getExportCommand() {
        if (!isReady()) return null;

        String command = "export XDG_RUNTIME_DIR='" + runtime.getAbsolutePath() + "' WAYLAND_DISPLAY='" + socketName + "'";
        return x11Display == null ? command : command + " DISPLAY='" + x11Display + "'";
    }

    public void start() {
        main.postDelayed(startupTimeout, 15000);
        new Thread(this::run, "Termux Wayland " + number).start();
    }

    public synchronized void close() {
        closed = true;
        endpoint = null;
        main.removeCallbacks(startupTimeout);
        Process running = process;
        if (running != null) {
            new Thread(() -> stopProcess(running), "Stop Termux Wayland " + number).start();
        }
    }

    private void onStartupTimeout() {
        if (isReady() || closed) return;
        close();
        failure = context.getString(R.string.wayland_start_timeout);
        changed.run();
    }

    private void run() {
        boolean runtimeCreated = false;
        String lastOutput = null;
        try {
            if (closed) return;
            Os.mkdir(runtime.getAbsolutePath(), 0700);
            runtimeCreated = true;

            ProcessBuilder builder = requestedX11 == null ?
                new ProcessBuilder(SERVER.getAbsolutePath()) : new ProcessBuilder(SERVER.getAbsolutePath(), requestedX11);
            builder.directory(new File(TermuxConstants.TERMUX_HOME_DIR_PATH));
            builder.redirectErrorStream(true);
            builder.environment().putAll(new TermuxShellEnvironment().getEnvironment(context, false));
            builder.environment().put("XDG_RUNTIME_DIR", runtime.getAbsolutePath());
            builder.environment().put("TERMUX_WAYLAND_EMBEDDED", "1");
            builder.environment().remove("WAYLAND_SOCKET");
            builder.environment().remove("WAYLAND_DISPLAY");
            builder.environment().remove("DISPLAY");

            Process server;
            synchronized (this) {
                if (closed) return;
                server = builder.start();
                process = server;
            }

            String waylandSocket = null;
            String readyX11 = null;
            String serverProof = null;
            try (BufferedReader output = new BufferedReader(new InputStreamReader(server.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = output.readLine()) != null) {
                    if (line.startsWith(WAYLAND_PREFIX)) {
                        String value = line.substring(WAYLAND_PREFIX.length());
                        if (value.matches("wayland-[0-9]+")) waylandSocket = value;
                    } else if (line.startsWith(X11_PREFIX)) {
                        String value = line.substring(X11_PREFIX.length());
                        if (value.equals(requestedX11)) readyX11 = value;
                    } else if (line.startsWith(PROOF_PREFIX)) {
                        String value = line.substring(PROOF_PREFIX.length());
                        if (value.matches("[0-9a-f]{32}")) serverProof = value;
                    } else if (line.startsWith(CODE_PREFIX)) {
                        Bridge.Endpoint ready = Bridge.Endpoint.parse(line.substring(CODE_PREFIX.length()));
                        if (waylandSocket == null || (requestedX11 != null && readyX11 == null)) {
                            throw new IOException(context.getString(R.string.wayland_invalid_startup));
                        }
                        String socket = waylandSocket;
                        String display = readyX11;
                        String readyProof = serverProof;
                        main.post(() -> {
                            if (closed) return;
                            main.removeCallbacks(startupTimeout);
                            socketName = socket;
                            x11Display = display;
                            proof = readyProof;
                            endpoint = ready;
                            changed.run();
                        });
                    } else if (!line.trim().isEmpty()) {
                        lastOutput = line.substring(0, Math.min(line.length(), 400));
                    }
                }
            }

            int status = server.waitFor();
            reportFailure(context.getString(R.string.wayland_server_exited, status), lastOutput);
        } catch (IOException | ErrnoException | IllegalArgumentException e) {
            reportFailure(context.getString(R.string.wayland_start_failed), e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            reportFailure(context.getString(R.string.wayland_start_failed), null);
        } finally {
            Process running;
            synchronized (this) {
                running = process;
                process = null;
            }
            if (running != null) stopProcess(running);
            if (runtimeCreated) cleanRuntime();
        }
    }

    private static void stopProcess(Process running) {
        running.destroy();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            if (!running.waitFor(3, TimeUnit.SECONDS)) running.destroyForcibly();
        } catch (InterruptedException e) {
            running.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private void reportFailure(String message, String detail) {
        main.post(() -> {
            if (closed) return;
            main.removeCallbacks(startupTimeout);
            endpoint = null;
            failure = detail == null ? message : message + "\n" + detail;
            changed.run();
        });
    }

    private void cleanRuntime() {
        // The compositor normally removes its own sockets. Clean up after forced termination too.
        File[] entries = runtime.listFiles();
        if (entries != null) {
            for (File entry : entries) entry.delete();
        }
        runtime.delete();
    }
}
