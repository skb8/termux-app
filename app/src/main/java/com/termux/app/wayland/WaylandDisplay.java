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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** The compositor process belongs to TermuxService and can run without an Android view. */
public final class WaylandDisplay {
    private static final String WAYLAND_PREFIX = "WAYLAND_DISPLAY=";
    private static final String X11_PREFIX = "DISPLAY=";
    private static final String PROOF_PREFIX = "Server proof: ";
    private static final String CODE_PREFIX = "Connection code: ";

    private final String id = UUID.randomUUID().toString();
    private final File runtime = new File(TermuxConstants.TERMUX_TMP_PREFIX_DIR_PATH, "tw-" + id);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final Runnable changed;
    private final Runnable stopped;
    private final List<Runnable> startupCallbacks = new ArrayList<>();
    private final int number;
    private final String requestedX11;
    private final String expectedSocket;
    private final Runnable startupTimeout = this::onStartupTimeout;

    private Process process;
    private volatile boolean closed;
    private boolean processStopped;
    private Bridge.Endpoint endpoint;
    private String proof;
    private String x11Display;
    private String failure;

    public WaylandDisplay(Context context, int number, boolean xwayland, Runnable changed, Runnable stopped) {
        this.context = context.getApplicationContext();
        this.number = number;
        this.requestedX11 = xwayland ? ":" + number : null;
        this.expectedSocket = "wayland-" + number;
        this.changed = changed;
        this.stopped = stopped;
    }

    public static boolean isInstalled(Context context) {
        return BundledWayland.executable(context).canExecute();
    }

    public static boolean isXwaylandInstalled() {
        return new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH, "Xwayland").canExecute();
    }

    public String getId() {
        return id;
    }

    public int getNumber() {
        return number;
    }

    public boolean hasStopped() {
        return processStopped;
    }

    public String getTitle() {
        return requestedX11 == null ? expectedSocket : context.getString(R.string.wayland_tab_title, requestedX11);
    }

    public boolean isReady() {
        return endpoint != null;
    }

    public boolean isStarting() {
        return !closed && !isReady() && !hasFailed();
    }

    public void whenStarted(Runnable callback) {
        if (isStarting()) startupCallbacks.add(callback);
        else callback.run();
    }

    private void notifyStartupComplete() {
        List<Runnable> callbacks = new ArrayList<>(startupCallbacks);
        startupCallbacks.clear();
        for (Runnable callback : callbacks) callback.run();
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
        environment.put("WAYLAND_DISPLAY", expectedSocket);
        if (x11Display != null) environment.put("DISPLAY", x11Display);
        return environment;
    }

    public String getExportCommand() {
        if (!isReady()) return null;

        String command = "export XDG_RUNTIME_DIR='" + runtime.getAbsolutePath() + "' WAYLAND_DISPLAY='" + expectedSocket + "'";
        return x11Display == null ? command : command + " DISPLAY='" + x11Display + "'";
    }

    public void start() {
        main.postDelayed(startupTimeout, 15000);
        new Thread(this::run, "Termux Wayland " + number).start();
    }

    public void close() {
        Process running;
        synchronized (this) {
            if (closed) return;
            closed = true;
            running = process;
        }
        endpoint = null;
        main.removeCallbacks(startupTimeout);
        if (running != null) {
            new Thread(() -> stopProcess(running), "Stop Termux Wayland " + number).start();
        }
        notifyStartupComplete();
    }

    private void onStartupTimeout() {
        if (isReady() || closed) return;
        failure = context.getString(R.string.wayland_start_timeout);
        close();
        changed.run();
    }

    private void run() {
        boolean runtimeCreated = false;
        String lastOutput = null;
        try {
            if (closed) return;
            File keymaps = BundledWayland.prepareKeymaps(context);
            if (closed) return;
            Os.mkdir(runtime.getAbsolutePath(), 0700);
            runtimeCreated = true;

            File executable = BundledWayland.executable(context);
            String serverPath = executable.getAbsolutePath();
            ProcessBuilder builder = requestedX11 == null ?
                new ProcessBuilder(serverPath) : new ProcessBuilder(serverPath, requestedX11);
            builder.directory(new File(TermuxConstants.TERMUX_HOME_DIR_PATH));
            builder.redirectErrorStream(true);
            builder.environment().putAll(new TermuxShellEnvironment().getEnvironment(context, false));
            builder.environment().put("XDG_RUNTIME_DIR", runtime.getAbsolutePath());
            builder.environment().put("TERMUX_WAYLAND_EMBEDDED", "1");
            builder.environment().put("TERMUX_WAYLAND_SOCKET", expectedSocket);
            builder.environment().put("XKB_CONFIG_ROOT", keymaps.getAbsolutePath());
            String libraryPath = builder.environment().get("LD_LIBRARY_PATH");
            builder.environment().put("LD_LIBRARY_PATH", executable.getParent() +
                (libraryPath == null || libraryPath.isEmpty() ? "" : ":" + libraryPath));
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
                        waylandSocket = line.substring(WAYLAND_PREFIX.length());
                    } else if (line.startsWith(X11_PREFIX)) {
                        String value = line.substring(X11_PREFIX.length());
                        if (value.equals(requestedX11)) readyX11 = value;
                    } else if (line.startsWith(PROOF_PREFIX)) {
                        String value = line.substring(PROOF_PREFIX.length());
                        if (value.matches("[0-9a-f]{32}")) serverProof = value;
                    } else if (line.startsWith(CODE_PREFIX)) {
                        Bridge.Endpoint ready = Bridge.Endpoint.parse(line.substring(CODE_PREFIX.length()));
                        if (!expectedSocket.equals(waylandSocket) || serverProof == null ||
                            (requestedX11 != null && readyX11 == null)) {
                            throw new IOException(context.getString(R.string.wayland_invalid_startup));
                        }
                        String display = readyX11;
                        String readyProof = serverProof;
                        main.post(() -> {
                            if (closed) return;
                            main.removeCallbacks(startupTimeout);
                            x11Display = display;
                            proof = readyProof;
                            endpoint = ready;
                            changed.run();
                            notifyStartupComplete();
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
            main.post(() -> {
                processStopped = true;
                stopped.run();
            });
        }
    }

    private static void stopProcess(Process running) {
        try {
            // The embedded compositor exits on stdin EOF and reaps Xwayland before returning.
            running.getOutputStream().close();
        } catch (IOException ignored) {
            // The pipe may already be closed if the process exited on its own.
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            running.destroy();
            return;
        }

        try {
            if (running.waitFor(2, TimeUnit.SECONDS)) return;
            running.destroy();
            if (!running.waitFor(2, TimeUnit.SECONDS)) {
                running.destroyForcibly();
                running.waitFor();
            }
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
            notifyStartupComplete();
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
