package server.db;

import server.model.AllowCommand;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class AllowCommandDAO {

    private Connection getConnection() throws SQLException {
        return dbConnect.getConnect();
    }

    // ======================================================
    // LẤY TẤT CẢ LỆNH ĐƯỢC PHÉP
    // ======================================================
    public List<AllowCommand> getAll() {
        List<AllowCommand> list = new ArrayList<>();
        String sql = "SELECT * FROM AllowCommand ORDER BY cmd_id DESC";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                AllowCommand ac = new AllowCommand();
                ac.setCmd_id(rs.getInt("cmd_id"));
                ac.setUser_id(rs.getInt("user_id"));
                ac.setCommand_text(rs.getString("command_text"));
                ac.setCreate_at(rs.getTimestamp("create_at"));
                ac.setIs_active(rs.getBoolean("is_active"));
                list.add(ac);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return list;
    }

    // ======================================================
    // LẤY THEO USER (USER CHỈ THẤY LỆNH CỦA RIÊNG MÌNH)
    // ======================================================
    public List<AllowCommand> getByUserId(int userId) {
        List<AllowCommand> list = new ArrayList<>();
        String sql = "SELECT * FROM AllowCommand WHERE user_id = ? AND is_active = 1";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();

            while (rs.next()) {
                AllowCommand ac = new AllowCommand();
                ac.setCmd_id(rs.getInt("cmd_id"));
                ac.setUser_id(rs.getInt("user_id"));
                ac.setCommand_text(rs.getString("command_text"));
                ac.setCreate_at(rs.getTimestamp("create_at"));
                ac.setIs_active(rs.getBoolean("is_active"));
                list.add(ac);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return list;
    }

    // ======================================================
    // THÊM LỆNH MỚI (CHỈ ADMIN)
    // ======================================================
    public boolean add(AllowCommand ac, int adminId) {

        String sql = "INSERT INTO AllowCommand (user_id, command_text, is_active, create_at) VALUES (?, ?, ?, NOW())";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, ac.getUser_id());
            ps.setString(2, ac.getCommand_text());
            ps.setBoolean(3, ac.getIs_active());

            return ps.executeUpdate() > 0;

        } catch (Exception e) {
            e.printStackTrace();
        }

        return false;
    }

    // ======================================================
    // XOÁ LỆNH
    // ======================================================
    public boolean delete(int cmdId, int adminId) {
        String sql = "DELETE FROM AllowCommand WHERE cmd_id = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, cmdId);
            return ps.executeUpdate() > 0;

        } catch (Exception e) {
            e.printStackTrace();
        }

        return false;
    }

    // ======================================================
    // UPDATE LỆNH
    // ======================================================
    public boolean update(AllowCommand ac, int adminId) {
        String sql = "UPDATE AllowCommand SET command_text = ?, is_active = ? WHERE cmd_id = ?";

        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, ac.getCommand_text());
            ps.setBoolean(2, ac.getIs_active());
            ps.setInt(3, ac.getCmd_id());

            return ps.executeUpdate() > 0;

        } catch (Exception e) {
            e.printStackTrace();
        }

        return false;
    }

    // ======================================================
    // KIỂM TRA LỆNH CÓ ĐƯỢC PHÉP CHẠY KHÔNG
    // ======================================================
   public boolean isCommandAllowed(String inputCmd, int userId, boolean isAdmin) {

    // ADMIN được phép chạy tất cả
    if (isAdmin) return true;

    String sql = "SELECT COUNT(*) FROM AllowedCommands "
               + "WHERE command_text = ? AND is_active = 1";

    try (Connection conn = dbConnect.getConnect();
         PreparedStatement ps = conn.prepareStatement(sql)) {

        ps.setString(1, inputCmd.trim());

        ResultSet rs = ps.executeQuery();
        if (rs.next()) {
            return rs.getInt(1) > 0;   // chỉ cần tồn tại là user chạy được
        }

    } catch (Exception e) {
        e.printStackTrace();
    }

    return false;
}

}
