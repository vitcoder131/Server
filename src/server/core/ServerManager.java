package server.core;

import server.db.UserDAO;
import server.db.CommandHistoryDAO;
import server.db.AllowCommandDAO;
import server.model.User;
import server.model.CommandHistory;
import server.model.AllowCommand;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;

public class ServerManager {

    private ServerSocket serverSocket;
    private Thread serverThread;
    private volatile boolean running = false;
    private int connectionCount = 0;

    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<>());

    private final ServerEvents events;

    // ====== CALLBACK CHO DASHBOARD ======
    public interface ApproveCallback {
        void approve();
        void reject();
    }

    public interface ServerEvents {
        void onLog(String text);
        void onConnectionChanged(int count);
        void onLoginRequest(String username, ApproveCallback callback);
    }

    public ServerManager(ServerEvents events) {
        this.events = events;
    }

    public boolean isRunning() {
        return running;
    }

    // =====================================================================
    // =========================== START SERVER =============================
    // =====================================================================
    public void startServer(int port) {
        if (running) return;

        serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                running = true;
                events.onLog("SERVER RUNNING ON PORT " + port);

                while (running) {
                    try {
                        Socket client = serverSocket.accept();

                        if (!running) {
                            client.close();
                            break;
                        }

                        synchronized (clients) {
                            clients.add(client);
                        }

                        connectionCount++;
                        events.onConnectionChanged(connectionCount);
                        events.onLog("Client connected: " + client.getInetAddress());

                        new Thread(() -> handleClient(client)).start();

                    } catch (IOException ex) {
                        if (running) events.onLog("ACCEPT ERROR: " + ex.getMessage());
                    }
                }

            } catch (Exception e) {
                events.onLog("SERVER ERROR: " + e.getMessage());
            }
        });

        serverThread.start();
    }

    // =====================================================================
    // =========================== STOP SERVER ==============================
    // =====================================================================
    public void stopServer() {
        running = false;

        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }

            synchronized (clients) {
                for (Socket s : clients) {
                    try {
                        s.close();
                    } catch (Exception ignored) {}
                }
                clients.clear();
            }

            connectionCount = 0;
            events.onConnectionChanged(0);
            events.onLog("SERVER STOPPED");

        } catch (Exception e) {
            events.onLog("ERROR STOPPING SERVER: " + e.getMessage());
        }
    }

    // =====================================================================
    // ============================ HANDLE CLIENT ===========================
    // =====================================================================
    private void handleClient(Socket socket) {

        try (
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true)
        ) {

            out.println("SERVER_READY");

            String username = in.readLine();
            String password = in.readLine();

            if (username == null || password == null) return;

            out.println("WAITING_FOR_APPROVAL");
            events.onLog("LOGIN REQUEST FROM: " + username);

            final Object lock = new Object();
            final boolean[] approved = {false};
            final boolean[] rejected = {false};

            // Gửi yêu cầu lên Dashboard
            events.onLoginRequest(username, new ApproveCallback() {
                @Override
                public void approve() {
                    synchronized (lock) {
                        approved[0] = true;
                        lock.notifyAll();
                    }
                }
                @Override
                public void reject() {
                    synchronized (lock) {
                        rejected[0] = true;
                        lock.notifyAll();
                    }
                }
            });

            // CHỜ ADMIN
            synchronized (lock) {
                while (!approved[0] && !rejected[0] && running && !socket.isClosed()) {
                    lock.wait();
                }
            }

            // Nếu admin từ chối
            if (rejected[0]) {
                out.println("AUTH_DECLINED");
                return;
            }

            // LOGIN DB
            UserDAO userDAO = new UserDAO();
            User user = userDAO.login(username, password);

            if (user == null) {
                out.println("AUTH_FAILED");
                return;
            }

            out.println("AUTH_OK:" + user.getFullName() + ":" + user.isAdmin());
            events.onLog("LOGIN OK FOR: " + username);

            AllowCommandDAO allowDAO = new AllowCommandDAO();
            CommandHistoryDAO histDAO = new CommandHistoryDAO();

            String command;

            // ================================================================
            // ======================= LẶP NHẬN COMMAND ========================
            // ================================================================
            while (running && !socket.isClosed() && (command = in.readLine()) != null) {

                // ==== LẤY DANH SÁCH LỆNH =====
                if (command.equals("GET_ALLOW_COMMANDS")) {
                    for (AllowCommand ac : allowDAO.getAll()) {
                        out.println(ac.getCmd_id() + "|" + ac.getCommand_text() + "|" + ac.getIs_active());
                    }
                    out.println("END");
                    continue;
                }

                // ==== ADMIN: THÊM LỆNH ====
                if (command.startsWith("ADD_ALLOW:")) {
                    if (!user.isAdmin()) {
                        out.println("DENIED");
                        continue;
                    }

                    String cmdText = command.substring("ADD_ALLOW:".length());

                    AllowCommand ac = new AllowCommand();
                    ac.setCommand_text(cmdText);
                    ac.setUser_id(user.getId());
                    ac.setIs_active(true);

                    allowDAO.add(ac, user.getId());

                    out.println("ALLOW_ADDED");
                    continue;
                }

                // ==== ADMIN: XOÁ LỆNH ====
                if (command.startsWith("DELETE_ALLOW:")) {
                    if (!user.isAdmin()) {
                        out.println("DENIED");
                        continue;
                    }

                    int id = Integer.parseInt(command.substring("DELETE_ALLOW:".length()));
                    allowDAO.delete(id, user.getId());

                    out.println("ALLOW_DELETED");
                    continue;
                }

                // ==== KIỂM TRA LỆNH CÓ ĐƯỢC PHÉP ====
                if (!allowDAO.isCommandAllowed(command, user.getId(), user.isAdmin())) {
                    out.println("COMMAND_NOT_ALLOWED");
                    continue;
                }

                // ==== EXECUTE =====
                events.onLog("EXECUTING FROM " + user.getUsername() + ": " + command);

                Process p = null;

                try {
                    p = Runtime.getRuntime().exec("cmd.exe /c " + command);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));

                    String line;
                    StringBuilder result = new StringBuilder();

                    while ((line = reader.readLine()) != null) {
                        out.println(line);
                        result.append(line).append("\n");
                    }

                    out.println("END");
                    p.waitFor();

                    histDAO.saveHistory(
                        user.getId(),
                        socket.getInetAddress().toString(),
                        command,
                        result.toString(),
                        socket.getInetAddress().toString()
                    );

                } catch (Exception ex) {
                    out.println("EXEC_ERROR: " + ex.getMessage());
                    out.println("END");
                } finally {
                    if (p != null) p.destroy();
                }
            }

        } catch (Exception e) {
            events.onLog("CLIENT ERROR: " + e.getMessage());
        } finally {

            synchronized (clients) {
                clients.remove(socket);
            }

            try {
                socket.close();
            } catch (Exception ignored) {}

            connectionCount--;
            if (connectionCount < 0) connectionCount = 0;

            events.onConnectionChanged(connectionCount);
            events.onLog("Client disconnected.");
        }
    }
}
