package main;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Serializable;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerDateModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledEditorKit;
import javax.swing.undo.UndoManager;

// ===== App Entry Point =====

/**
 * Future Self Letter Platform - Eclipse-ready Java 8 Swing desktop application.
 * Writes time-locked, AES-256-GCM encrypted letters to your future self with
 * goal tracking, photo attachments, reflection reviews, and SMTP/outbox delivery.
 */
public class SoftwareEng {
    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {}
        Theme.install();
        SwingUtilities.invokeLater(() -> new LoginFrame().setVisible(true));
    }
}

// ===== Models =====

/** Status a goal can have. PENDING means "not reviewed yet". */
enum GoalStatus {
    PENDING("Not reviewed"), ACHIEVED("Achieved"), IN_PROGRESS("In progress"), DROPPED("Dropped");

    private final String label;
    GoalStatus(String label) { this.label = label; }
    @Override public String toString() { return label; }
}

class Goal implements Serializable {
    private static final long serialVersionUID = 1L;
    String text;
    GoalStatus status = GoalStatus.PENDING;

    Goal(String text) { this.text = text; }
}

/** A photo attached to a letter. Bytes live inside the encrypted letters file. */
class Attachment implements Serializable {
    private static final long serialVersionUID = 1L;
    String name;
    byte[] data;

    Attachment(String name, byte[] data) {
        this.name = name;
        this.data = data;
    }
}

enum LetterState { DRAFT, SCHEDULED, DELIVERED }

/** Dashboard category of a letter at a given moment. */
enum Category { DRAFT, SCHEDULED, SEALED, DELIVERED }

class Letter implements Serializable {
    private static final long serialVersionUID = 1L;

    final String id = UUID.randomUUID().toString();
    String title = "";
    String html = "";                 // rich text body (HTML)
    long createdAt = System.currentTimeMillis();
    long deliverAt;                   // when the email is sent
    long lockAt;                      // after this moment the letter is sealed
    LetterState state = LetterState.DRAFT;
    boolean reminderSent;
    long deliveredAt;
    List<Goal> goals = new ArrayList<>();
    List<Attachment> attachments = new ArrayList<>();
    String reply = "";                // reflection written after delivery
    long repliedAt;
    String mood = "Reflection";       // optional editorial mood/theme tag
    boolean pinned;

    Category category(long now) {
        switch (state) {
            case DRAFT: return Category.DRAFT;
            case DELIVERED: return Category.DELIVERED;
            default: return now >= lockAt ? Category.SEALED : Category.SCHEDULED;
        }
    }

    String safeMood() {
        return (mood == null || mood.trim().isEmpty()) ? "Reflection" : mood;
    }

    String plainText() {
        if (html == null || html.isEmpty()) return "";
        String body = Mailer.bodyOf(html);
        return body.replaceAll("(?is)<style.*?</style>", " ")
                .replaceAll("(?s)<[^>]*>", " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replaceAll("\\s+", " ")
                .trim();
    }

    String preview(int maxChars) {
        String p = plainText();
        if (p.isEmpty()) return "No written body yet...";
        return p.length() <= maxChars ? p : p.substring(0, maxChars - 3).trim() + "...";
    }

    int wordCount() {
        String p = plainText();
        if (p.isEmpty()) return 0;
        return p.split("\\s+").length;
    }

    @Override public String toString() {
        return (title == null || title.trim().isEmpty()) ? "(untitled)" : title;
    }
}

/** Account record. The password is never stored: only a salted PBKDF2 hash. */
class Account implements Serializable {
    private static final long serialVersionUID = 1L;
    String username;
    byte[] authSalt, authHash;
    byte[] keySalt;
    String email = "";
    String backupEmail = "";
    long createdAt = System.currentTimeMillis();
}

// ===== Crypto =====

/** Password hashing (PBKDF2) and encryption at rest (AES-256-GCM). */
final class Crypto {
    private static final SecureRandom RND = new SecureRandom();
    private static final int ITERATIONS = 120_000;

    private Crypto() {}

    static byte[] random(int n) {
        byte[] b = new byte[n];
        RND.nextBytes(b);
        return b;
    }

    static byte[] pbkdf2(char[] password, byte[] salt, int bits) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, bits);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    /** Output layout: 12-byte IV followed by ciphertext+tag. */
    static byte[] encrypt(byte[] key, byte[] plain) throws GeneralSecurityException {
        byte[] iv = random(12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return out;
    }

    static byte[] decrypt(byte[] key, byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(data, 0, 12)));
        return c.doFinal(data, 12, data.length - 12);
    }

    static int passwordStrength(char[] pw) {
        if (pw == null || pw.length == 0) return 0;
        int score = 0;
        if (pw.length >= 6) score += 25;
        if (pw.length >= 10) score += 20;
        boolean upper = false, lower = false, digit = false, sym = false;
        for (char c : pw) {
            if (Character.isUpperCase(c)) upper = true;
            else if (Character.isLowerCase(c)) lower = true;
            else if (Character.isDigit(c)) digit = true;
            else sym = true;
        }
        if (upper) score += 15;
        if (lower) score += 10;
        if (digit) score += 15;
        if (sym) score += 15;
        return Math.min(100, score);
    }
}

// ===== Fmt =====

final class Fmt {
    private Fmt() {}

    static String date(long t) {
        if (t <= 0) return "Unknown";
        return new SimpleDateFormat("d MMM yyyy").format(new Date(t));
    }

    static String dateTime(long t) {
        if (t <= 0) return "Unknown";
        return new SimpleDateFormat("d MMM yyyy, HH:mm").format(new Date(t));
    }

    /** "3 d 4 h", "12 min", ... */
    static String countdown(long millis) {
        if (millis <= 0) return "due now";
        long m = millis / 60_000, h = m / 60, d = h / 24;
        if (d >= 365) return (d / 365) + " y " + (d % 365) / 30 + " mo";
        if (d >= 1) return d + " d " + (h % 24) + " h";
        if (h >= 1) return h + " h " + (m % 60) + " min";
        return Math.max(1, m) + " min";
    }

    /** Live ticking countdown for sealed vault inspector. */
    static String countdownDetailed(long millis) {
        if (millis <= 0) return "00d : 00h : 00m : 00s";
        long totalSec = millis / 1000;
        long sec = totalSec % 60;
        long min = (totalSec / 60) % 60;
        long hr = (totalSec / 3600) % 24;
        long days = totalSec / 86400;
        return String.format("%dd : %02dh : %02dm : %02ds", days, hr, min, sec);
    }
}

// ===== Store & Session =====

final class Validate {
    private Validate() {}
    static boolean safeName(String u) { return Store.validUsername(u); }
}

/** File-based storage: one folder per user under ~/.futureself/users. */
final class Store {
    static final Path ROOT = Paths.get(System.getProperty("user.home"), ".futureself");

    private Store() {}

    static Path userDir(String username) { return ROOT.resolve("users").resolve(username); }

    static boolean validUsername(String u) { return u != null && u.matches("[A-Za-z0-9_]{3,20}"); }

    static Session signUp(String username, char[] password, String email, String backup) throws Exception {
        if (!validUsername(username)) throw new IllegalArgumentException("Username must be 3-20 letters, digits or _");
        if (password.length < 6) throw new IllegalArgumentException("Password must be at least 6 characters");
        if (!Mailer.isValid(email)) throw new IllegalArgumentException("Please enter a valid email address");
        if (!backup.isEmpty() && !Mailer.isValid(backup)) throw new IllegalArgumentException("Backup email is not valid");
        Path dir = userDir(username);
        if (Files.exists(dir.resolve("account.dat"))) throw new IllegalArgumentException("That username is taken");
        Files.createDirectories(dir);

        Account a = new Account();
        a.username = username;
        a.authSalt = Crypto.random(16);
        a.keySalt = Crypto.random(16);
        a.authHash = Crypto.pbkdf2(password, a.authSalt, 256);
        a.email = email;
        a.backupEmail = backup;
        a.createdAt = System.currentTimeMillis();
        Session s = new Session(a, Crypto.pbkdf2(password, a.keySalt, 256), dir, new ArrayList<>());
        s.save();
        return s;
    }

    static Session login(String username, char[] password) throws Exception {
        if (!Validate.safeName(username))
            throw new IllegalArgumentException("Wrong username or password");
        Path dir = userDir(username);
        Path accFile = dir.resolve("account.dat");
        if (!Files.exists(accFile))
            throw new IllegalArgumentException("Wrong username or password");
        Account a;
        try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(accFile))) {
            a = (Account) in.readObject();
        }
        if (!MessageDigest.isEqual(a.authHash, Crypto.pbkdf2(password, a.authSalt, 256)))
            throw new IllegalArgumentException("Wrong username or password");

        byte[] key = Crypto.pbkdf2(password, a.keySalt, 256);
        List<Letter> letters = new ArrayList<>();
        Path lf = dir.resolve("letters.dat");
        if (Files.exists(lf)) {
            byte[] plain = Crypto.decrypt(key, Files.readAllBytes(lf));
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(plain))) {
                @SuppressWarnings("unchecked") List<Letter> l = (List<Letter>) in.readObject();
                letters = l;
            }
        }
        return new Session(a, key, dir, letters);
    }
}

/** A logged-in user: account, encryption key and decrypted letters (kept in memory only). */
final class Session {
    final Account account;
    private byte[] key;
    private final Path dir;
    final List<Letter> letters;

    Session(Account account, byte[] key, Path dir, List<Letter> letters) {
        this.account = account;
        this.key = key;
        this.dir = dir;
        this.letters = letters;
    }

    synchronized void save() {
        try {
            Files.createDirectories(dir);
            try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(dir.resolve("account.dat")))) {
                out.writeObject(account);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bos)) {
                out.writeObject(new ArrayList<>(letters));
            }
            Files.write(dir.resolve("letters.dat"), Crypto.encrypt(key, bos.toByteArray()));
        } catch (Exception e) {
            throw new RuntimeException("Could not save data: " + e.getMessage(), e);
        }
    }

    synchronized void saveLetter(Letter l) {
        if (!letters.contains(l)) letters.add(l);
        save();
    }

    synchronized void delete(Letter l) {
        letters.remove(l);
        save();
    }

    synchronized List<Letter> snapshot() { return new ArrayList<>(letters); }

    synchronized void changePassword(char[] currentPw, char[] newPw) throws Exception {
        if (newPw == null || newPw.length < 6)
            throw new IllegalArgumentException("New password must be at least 6 characters.");
        if (!MessageDigest.isEqual(account.authHash, Crypto.pbkdf2(currentPw, account.authSalt, 256)))
            throw new IllegalArgumentException("Current password is incorrect.");
        byte[] newAuthSalt = Crypto.random(16);
        byte[] newKeySalt = Crypto.random(16);
        byte[] newAuthHash = Crypto.pbkdf2(newPw, newAuthSalt, 256);
        byte[] newKey = Crypto.pbkdf2(newPw, newKeySalt, 256);
        account.authSalt = newAuthSalt;
        account.keySalt = newKeySalt;
        account.authHash = newAuthHash;
        this.key = newKey;
        save();
    }

    static void exportHtml(Letter l, Path dest) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset='UTF-8'><title>")
          .append(Mailer.esc(l.toString())).append("</title>")
          .append("<style>body{font-family:Georgia,serif;background:#f7f4ec;color:#222;margin:40px auto;max-width:740px;line-height:1.65;padding:0 20px}")
          .append(".card{background:#fffdf8;border:1px solid #e2d9c5;border-radius:10px;padding:32px;box-shadow:0 8px 24px rgba(0,0,0,.06)}")
          .append(".meta{color:#6d6658;font-size:13px;margin-bottom:20px}.tag{display:inline-block;background:#f0e7d4;color:#6e5528;padding:3px 10px;border-radius:99px;font-size:12px}")
          .append("h1{margin-bottom:6px}hr{border:none;border-top:1px solid #e7dfd0;margin:24px 0}</style></head><body><div class='card'>")
          .append("<span class='tag'>").append(Mailer.esc(l.safeMood())).append("</span>")
          .append("<h1>").append(Mailer.esc(l.toString())).append("</h1>")
          .append("<div class='meta'>Written ").append(Fmt.dateTime(l.createdAt));
        if (l.deliveredAt > 0) sb.append(" &middot; Delivered ").append(Fmt.dateTime(l.deliveredAt));
        sb.append("</div>").append(Mailer.bodyOf(l.html));
        if (!l.goals.isEmpty()) {
            sb.append("<hr><h3>Goals</h3><ul>");
            for (Goal g : l.goals) {
                sb.append("<li><b>[").append(Mailer.esc(g.status.toString())).append("]</b> ")
                  .append(Mailer.esc(g.text)).append("</li>");
            }
            sb.append("</ul>");
        }
        if (l.reply != null && !l.reply.trim().isEmpty()) {
            sb.append("<hr><h3>Reflection Reply</h3><p>")
              .append(Mailer.esc(l.reply).replace("\n", "<br>")).append("</p>");
        }
        sb.append("</div></body></html>");
        Files.write(dest, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    static void exportText(Letter l, Path dest) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append(l.toString()).append("\n");
        sb.append("Mood: ").append(l.safeMood()).append("\n");
        sb.append("Written: ").append(Fmt.dateTime(l.createdAt)).append("\n");
        if (l.deliveredAt > 0) sb.append("Delivered: ").append(Fmt.dateTime(l.deliveredAt)).append("\n");
        sb.append("--------------------------------------------------\n\n");
        sb.append(l.plainText()).append("\n");
        if (!l.goals.isEmpty()) {
            sb.append("\nGoals:\n");
            for (Goal g : l.goals) sb.append(" - [").append(g.status).append("] ").append(g.text).append("\n");
        }
        if (l.reply != null && !l.reply.trim().isEmpty()) {
            sb.append("\nReflection Reply:\n").append(l.reply).append("\n");
        }
        Files.write(dest, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    List<String> processDue() {
        long now = System.currentTimeMillis();
        List<Letter> due = new ArrayList<>(), remind = new ArrayList<>();
        for (Letter l : snapshot()) {
            if (l.state != LetterState.SCHEDULED) continue;
            if (l.deliverAt <= now) due.add(l);
            else if (!l.reminderSent && l.deliverAt - now <= 7L * 24 * 3600 * 1000) remind.add(l);
        }
        List<String> events = new ArrayList<>();

        for (Letter l : remind) {
            try {
                for (String to : recipients())
                    Mailer.send(to, "Reminder: your letter arrives on " + Fmt.date(l.deliverAt), Mailer.reminderEmail(l));
                synchronized (this) { l.reminderSent = true; }
                events.add("Reminder sent for \"" + l + "\" (arrives " + Fmt.dateTime(l.deliverAt) + ").");
            } catch (IOException e) {
                events.add("Could not send reminder for \"" + l + "\": " + e.getMessage());
            }
        }
        for (Letter l : due) {
            try {
                String status = "";
                for (String to : recipients())
                    status = Mailer.send(to, "A letter from your past self: " + l, Mailer.deliveryEmail(l));
                synchronized (this) {
                    if (l.state == LetterState.SCHEDULED) {
                        l.state = LetterState.DELIVERED;
                        l.deliveredAt = System.currentTimeMillis();
                    }
                }
                events.add("Delivered \"" + l + "\" (" + status + ").");
            } catch (IOException e) {
                events.add("Delivery of \"" + l + "\" failed, will retry: " + e.getMessage());
            }
        }
        if (!remind.isEmpty() || !due.isEmpty()) save();
        return events;
    }

    private List<String> recipients() {
        List<String> r = new ArrayList<>();
        r.add(account.email);
        if (!account.backupEmail.isEmpty() && !account.backupEmail.equals(account.email)) r.add(account.backupEmail);
        return r;
    }
}

// ===== Mailer =====

final class Mailer {
    static final Path OUTBOX = Store.ROOT.resolve("outbox");
    static final Path SMTP_CFG = Store.ROOT.resolve("smtp.properties");
    static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    private Mailer() {}

    static boolean isValid(String email) { return email != null && EMAIL.matcher(email).matches(); }

    static boolean isSmtpConfigured() { return Files.exists(SMTP_CFG); }

    static Properties loadSmtpConfig() {
        Properties p = new Properties();
        if (Files.exists(SMTP_CFG)) {
            try (InputStream in = Files.newInputStream(SMTP_CFG)) { p.load(in); } catch (IOException ignored) {}
        }
        return p;
    }

    static void saveSmtpConfig(Properties p) throws IOException {
        Files.createDirectories(Store.ROOT);
        try (OutputStream out = Files.newOutputStream(SMTP_CFG)) {
            p.store(out, "Future Self Letter Platform SMTP Settings");
        }
    }

    static void clearSmtpConfig() throws IOException {
        Files.deleteIfExists(SMTP_CFG);
    }

    static String send(String to, String subject, String html) throws IOException {
        if (!isValid(to)) throw new IOException("Invalid email address: " + to);
        Files.createDirectories(OUTBOX);
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmssSSS").format(new Date());
        Path copy = OUTBOX.resolve(stamp + "_" + to.replaceAll("[^A-Za-z0-9.@_-]", "_") + ".html");
        String doc = "<html><head><meta charset='UTF-8'></head><body style='font-family:Georgia,serif;background:#f8f5ed;padding:24px'>"
                + "<div style='max-width:680px;margin:0 auto;background:#ffffff;border:1px solid #e4dccb;border-radius:10px;padding:24px'>"
                + "<p style='color:#6b7280;font-size:12px;margin-top:0'><b>To:</b> " + esc(to)
                + "<br><b>Subject:</b> " + esc(subject) + "</p><hr style='border:none;border-top:1px solid #ece6d9'>"
                + html + "</div></body></html>";
        Files.write(copy, doc.getBytes(StandardCharsets.UTF_8));

        if (!Files.exists(SMTP_CFG)) return "saved to outbox";
        try {
            Properties p = loadSmtpConfig();
            smtp(p, to, subject, html);
            return "sent via SMTP";
        } catch (IOException e) {
            return "saved to outbox (SMTP failed: " + e.getMessage() + ")";
        }
    }

    static void testSmtp(Properties p, String to) throws IOException {
        if (!isValid(to)) throw new IOException("Please enter a valid recipient email.");
        String html = "<div style='font-family:Georgia,serif'><h2>SMTP Connection Verified</h2>"
                + "<p>Your Future Self Letter Platform SMTP configuration works properly.</p></div>";
        smtp(p, to, "Future Self Platform - SMTP Test", html);
    }

    private static void smtp(Properties p, String to, String subject, String html) throws IOException {
        String host = p.getProperty("host", "").trim();
        if (host.isEmpty()) throw new IOException("SMTP host is empty");
        String from = p.getProperty("from", p.getProperty("user", "")).trim();
        if (!isValid(from)) throw new IOException("Invalid 'from' address in smtp.properties");
        int port = Integer.parseInt(p.getProperty("port", "465").trim());
        try (SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket(host, port)) {
            s.setSoTimeout(15_000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            Writer out = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8);
            expect(in, "220");
            cmd(in, out, "EHLO localhost", "250");
            cmd(in, out, "AUTH LOGIN", "334");
            cmd(in, out, b64(p.getProperty("user", "")), "334");
            cmd(in, out, b64(p.getProperty("password", "")), "235");
            cmd(in, out, "MAIL FROM:<" + from + ">", "250");
            cmd(in, out, "RCPT TO:<" + to + ">", "250");
            cmd(in, out, "DATA", "354");
            String msg = "From: " + from + "\r\nTo: " + to + "\r\n"
                    + "Subject: =?UTF-8?B?" + b64(subject) + "?=\r\n"
                    + "MIME-Version: 1.0\r\nContent-Type: text/html; charset=UTF-8\r\n"
                    + "Content-Transfer-Encoding: base64\r\n\r\n"
                    + Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.UTF_8))
                            .encodeToString(html.getBytes(StandardCharsets.UTF_8))
                    + "\r\n.";
            cmd(in, out, msg, "250");
            out.write("QUIT\r\n");
            out.flush();
        }
    }

    private static String b64(String s) { return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8)); }

    private static void cmd(BufferedReader in, Writer out, String line, String code) throws IOException {
        out.write(line + "\r\n");
        out.flush();
        expect(in, code);
    }

    private static void expect(BufferedReader in, String code) throws IOException {
        String line;
        do {
            line = in.readLine();
            if (line == null) throw new IOException("connection closed");
        } while (line.length() > 3 && line.charAt(3) == '-');
        if (!line.startsWith(code)) throw new IOException("SMTP said: " + line);
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String bodyOf(String html) {
        if (html == null) return "";
        Matcher m = Pattern.compile("(?is)<body[^>]*>(.*)</body>").matcher(html);
        return m.find() ? m.group(1) : html;
    }

    static String deliveryEmail(Letter l) {
        StringBuilder sb = new StringBuilder();
        sb.append("<div style='font-family:Georgia,serif;max-width:640px;color:#222'>");
        sb.append("<p style='text-transform:uppercase;letter-spacing:2px;font-size:11px;color:#997a3d;margin-bottom:4px'>")
          .append(esc(l.safeMood())).append("</p>");
        sb.append("<h2 style='margin-top:0'>A letter from your past self</h2>");
        sb.append("<p style='color:#666'>You wrote this on ").append(Fmt.date(l.createdAt)).append(".</p>");
        sb.append("<h3>").append(esc(l.toString())).append("</h3>");
        sb.append(bodyOf(l.html));
        if (!l.goals.isEmpty()) {
            sb.append("<h3>Goals you set</h3><ul>");
            for (Goal g : l.goals) sb.append("<li>").append(esc(g.text)).append("</li>");
            sb.append("</ul>");
        }
        if (!l.attachments.isEmpty())
            sb.append("<p><i>").append(l.attachments.size()).append(" photo(s) are waiting for you in the app.</i></p>");
        sb.append("<hr><p style='font-size:13px;color:#555'>Open <b>Future Self Letter Platform</b> and go to the <b>Delivered</b> section to review your goals ")
          .append("and write a reply to your past self.</p></div>");
        return sb.toString();
    }

    static String reminderEmail(Letter l) {
        return "<div style='font-family:Georgia,serif;color:#222'><h2>Your letter arrives soon</h2>"
                + "<p>Your letter <b>" + esc(l.toString()) + "</b> will be emailed to this address on <b>"
                + Fmt.dateTime(l.deliverAt) + "</b>.</p>"
                + "<p>If this address is no longer correct, open the app and update your email (or add a backup address) "
                + "under <b>Account</b>.</p></div>";
    }
}

// ===== Visual Design System & Custom Swing Components =====

final class Theme {
    static final Color BG = new Color(0x0D1117);
    static final Color SIDEBAR = new Color(0x121722);
    static final Color SURFACE = new Color(0x161C28);
    static final Color SURFACE_ALT = new Color(0x1E2636);
    static final Color SURFACE_HOVER = new Color(0x252F42);
    static final Color BORDER = new Color(0x2B3548);
    static final Color BORDER_STRONG = new Color(0x3D4A63);

    static final Color TEXT = new Color(0xF3F5F9);
    static final Color MUTED = new Color(0x9AA4B8);
    static final Color DIM = new Color(0x6B758A);

    static final Color ACCENT = new Color(0xD4AF6A);
    static final Color ACCENT_HOVER = new Color(0xE2C182);
    static final Color ACCENT_DARK = new Color(0x4E3F24);

    static final Color SUCCESS = new Color(0x3FB984);
    static final Color WARNING = new Color(0xE5A93C);
    static final Color DANGER = new Color(0xE05D6F);
    static final Color INFO = new Color(0x5EA2EF);

    static final Color PAPER = new Color(0xFBF7EE);
    static final Color PAPER_TEXT = new Color(0x23252C);
    static final Color PAPER_BORDER = new Color(0xDFD5BF);

    static final Font FONT_UI = new Font("SansSerif", Font.PLAIN, 13);
    static final Font FONT_BOLD = new Font("SansSerif", Font.BOLD, 13);
    static final Font FONT_SMALL = new Font("SansSerif", Font.PLAIN, 11);
    static final Font FONT_TITLE = new Font("SansSerif", Font.BOLD, 22);
    static final Font FONT_SERIF = new Font("Serif", Font.PLAIN, 16);

    private Theme() {}

    static void install() {
        UIManager.put("Panel.background", BG);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("OptionPane.messageForeground", TEXT);
        UIManager.put("OptionPane.foreground", TEXT);
        UIManager.put("Button.background", SURFACE_ALT);
        UIManager.put("Button.foreground", TEXT);
        UIManager.put("Button.select", ACCENT_DARK);
        UIManager.put("Button.focus", new Color(0, 0, 0, 0));
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Label.font", FONT_UI);
        UIManager.put("TextField.background", SURFACE_ALT);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", ACCENT);
        UIManager.put("PasswordField.background", SURFACE_ALT);
        UIManager.put("PasswordField.foreground", TEXT);
        UIManager.put("PasswordField.caretForeground", ACCENT);
        UIManager.put("TextArea.background", SURFACE);
        UIManager.put("TextArea.foreground", TEXT);
        UIManager.put("ComboBox.background", SURFACE_ALT);
        UIManager.put("ComboBox.foreground", TEXT);
        UIManager.put("ComboBox.selectionBackground", ACCENT_DARK);
        UIManager.put("ComboBox.selectionForeground", TEXT);
        UIManager.put("List.background", SURFACE);
        UIManager.put("List.foreground", TEXT);
        UIManager.put("List.selectionBackground", ACCENT_DARK);
        UIManager.put("List.selectionForeground", TEXT);
        UIManager.put("ScrollPane.background", SURFACE);
        UIManager.put("Viewport.background", SURFACE);
        UIManager.put("SplitPane.background", BG);
        UIManager.put("SplitPaneDivider.border", BorderFactory.createEmptyBorder());
        UIManager.put("TitledBorder.titleColor", ACCENT);
        UIManager.put("ToolTip.background", SURFACE_ALT);
        UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ToolTip.border", BorderFactory.createLineBorder(BORDER));
        UIManager.put("CheckBox.background", SURFACE);
        UIManager.put("CheckBox.foreground", TEXT);
        UIManager.put("MenuItem.background", SURFACE_ALT);
        UIManager.put("MenuItem.foreground", TEXT);
        UIManager.put("PopupMenu.background", SURFACE_ALT);
        UIManager.put("PopupMenu.border", BorderFactory.createLineBorder(BORDER));
    }

    static Color categoryColor(Category c) {
        switch (c) {
            case DRAFT: return INFO;
            case SCHEDULED: return WARNING;
            case SEALED: return ACCENT;
            case DELIVERED: return SUCCESS;
            default: return MUTED;
        }
    }

    static String categoryLabel(Category c) {
        switch (c) {
            case DRAFT: return "DRAFT";
            case SCHEDULED: return "SCHEDULED";
            case SEALED: return "SEALED";
            case DELIVERED: return "DELIVERED";
            default: return "";
        }
    }

    static Color goalColor(GoalStatus st) {
        switch (st) {
            case ACHIEVED: return SUCCESS;
            case IN_PROGRESS: return INFO;
            case DROPPED: return DANGER;
            default: return MUTED;
        }
    }
}

final class Ui {
    private Ui() {}

    enum BtnStyle { PRIMARY, SECONDARY, GHOST, DANGER }

    static class RoundedPanel extends JPanel {
        private int radius;
        private Color fill;
        private Color fillBottom;
        private Color borderColor;

        RoundedPanel(int radius, Color fill, Color borderColor) {
            this(radius, fill, null, borderColor);
        }

        RoundedPanel(int radius, Color fill, Color fillBottom, Color borderColor) {
            this.radius = radius;
            this.fill = fill;
            this.fillBottom = fillBottom;
            this.borderColor = borderColor;
            setOpaque(false);
        }

        void setColors(Color fill, Color borderColor) {
            this.fill = fill;
            this.borderColor = borderColor;
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (fillBottom != null) {
                g2.setPaint(new GradientPaint(0, 0, fill, 0, h, fillBottom));
            } else {
                g2.setColor(fill);
            }
            g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius, radius));
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius, radius));
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class ModernButton extends JButton {
        private BtnStyle style;
        private final int radius;
        private boolean hover;
        private boolean pressed;

        ModernButton(String text, BtnStyle style) {
            this(text, style, 10, new Insets(9, 16, 9, 16));
        }

        ModernButton(String text, BtnStyle style, int radius, Insets pad) {
            super(text);
            this.style = style;
            this.radius = radius;
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(new Font("SansSerif", Font.BOLD, 12));
            setMargin(pad);
            setBorder(BorderFactory.createEmptyBorder(pad.top, pad.left, pad.bottom, pad.right));
            syncForeground();
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; syncForeground(); repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; pressed = false; syncForeground(); repaint(); }
                @Override public void mousePressed(MouseEvent e) { pressed = true; repaint(); }
                @Override public void mouseReleased(MouseEvent e) { pressed = false; repaint(); }
            });
        }

        void setButtonStyle(BtnStyle style) {
            this.style = style;
            syncForeground();
            repaint();
        }

        @Override public void setEnabled(boolean b) {
            super.setEnabled(b);
            syncForeground();
        }

        private void syncForeground() {
            if (style == null) return;
            Color fg;
            switch (style) {
                case PRIMARY: fg = !isEnabled() ? Theme.MUTED : new Color(0x14171F); break;
                case DANGER: fg = Theme.DANGER; break;
                case GHOST: fg = hover ? Theme.TEXT : Theme.MUTED; break;
                default: fg = isEnabled() ? Theme.TEXT : Theme.DIM;
            }
            setForeground(fg);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            Color bg, bd;
            switch (style) {
                case PRIMARY:
                    bg = !isEnabled() ? Theme.ACCENT_DARK
                            : pressed ? new Color(0xB89350)
                            : hover ? Theme.ACCENT_HOVER : Theme.ACCENT;
                    bd = bg;
                    break;
                case DANGER:
                    bg = pressed ? new Color(0x9E3644)
                            : hover ? new Color(0x52222B) : new Color(0x3B1A22);
                    bd = new Color(0x7A3240);
                    break;
                case GHOST:
                    bg = pressed ? Theme.SURFACE_HOVER
                            : hover ? Theme.SURFACE_ALT : new Color(0, 0, 0, 0);
                    bd = hover ? Theme.BORDER : new Color(0, 0, 0, 0);
                    break;
                default:
                    bg = pressed ? Theme.BORDER
                            : hover ? Theme.SURFACE_HOVER : Theme.SURFACE_ALT;
                    bd = hover ? Theme.BORDER_STRONG : Theme.BORDER;
            }
            if (bg.getAlpha() > 0) {
                g2.setColor(bg);
                g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius, radius));
            }
            if (bd.getAlpha() > 0) {
                g2.setColor(bd);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius, radius));
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class NavButton extends JButton {
        private boolean active;
        private boolean hover;
        private int badgeCount = -1;

        NavButton(String label) {
            super(label);
            setHorizontalAlignment(SwingConstants.LEFT);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(new Font("SansSerif", Font.BOLD, 13));
            setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 12));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
            setForeground(Theme.MUTED);
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; setForeground(Theme.TEXT); repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; setForeground(active ? Theme.TEXT : Theme.MUTED); repaint(); }
            });
        }

        void setActive(boolean active) {
            this.active = active;
            setForeground(active || hover ? Theme.TEXT : Theme.MUTED);
            repaint();
        }

        void setBadgeCount(int count) {
            this.badgeCount = count;
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (active) {
                g2.setColor(new Color(0x232B3D));
                g2.fill(new RoundRectangle2D.Float(0, 1, w, h - 2, 10, 10));
                g2.setColor(Theme.ACCENT);
                g2.fill(new RoundRectangle2D.Float(2, 8, 3.5f, h - 16, 4, 4));
            } else if (hover) {
                g2.setColor(Theme.SURFACE_ALT);
                g2.fill(new RoundRectangle2D.Float(0, 1, w, h - 2, 10, 10));
            }
            super.paintComponent(g2);

            if (badgeCount >= 0) {
                String txt = String.valueOf(badgeCount);
                Font f = Theme.FONT_SMALL.deriveFont(Font.BOLD);
                g2.setFont(f);
                FontMetrics fm = g2.getFontMetrics();
                int bw = Math.max(24, fm.stringWidth(txt) + 12);
                int bh = 20;
                int bx = w - bw - 10;
                int by = (h - bh) / 2;
                g2.setColor(active ? Theme.ACCENT : Theme.SURFACE_HOVER);
                g2.fill(new RoundRectangle2D.Float(bx, by, bw, bh, 10, 10));
                g2.setColor(active ? new Color(0x14171F) : Theme.MUTED);
                g2.drawString(txt, bx + (bw - fm.stringWidth(txt)) / 2, by + ((bh - fm.getHeight()) / 2) + fm.getAscent());
            }
            g2.dispose();
        }
    }

    static class PillBadge extends JLabel {
        private Color pillColor;

        PillBadge(String text, Color color) {
            super(text);
            this.pillColor = color;
            setForeground(color);
            setFont(new Font("SansSerif", Font.BOLD, 10));
            setOpaque(false);
            setHorizontalAlignment(SwingConstants.CENTER);
            setBorder(BorderFactory.createEmptyBorder(3, 9, 3, 9));
        }

        void setPill(String text, Color color) {
            setText(text);
            this.pillColor = color;
            setForeground(color);
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            Color bg = new Color(pillColor.getRed(), pillColor.getGreen(), pillColor.getBlue(), 38);
            Color bd = new Color(pillColor.getRed(), pillColor.getGreen(), pillColor.getBlue(), 110);
            g2.setColor(bg);
            g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, h, h));
            g2.setColor(bd);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, h, h));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class ProgressBarView extends JComponent {
        private int value; // 0..100
        private Color barColor = Theme.ACCENT;

        ProgressBarView() {
            setPreferredSize(new Dimension(120, 8));
            setMinimumSize(new Dimension(60, 8));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        }

        void setProgress(int value, Color color) {
            this.value = Math.max(0, Math.min(100, value));
            this.barColor = color;
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.setColor(Theme.SURFACE_ALT);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, h, h));
            int fillW = (int) Math.round((w * value) / 100.0);
            if (fillW > 0) {
                g2.setColor(barColor);
                g2.fill(new RoundRectangle2D.Float(0, 0, Math.max(h, fillW), h, h, h));
            }
            g2.dispose();
        }
    }

    static class AvatarBadge extends JComponent {
        private final String initial;

        AvatarBadge(String username) {
            this.initial = (username == null || username.isEmpty()) ? "?" : username.substring(0, 1).toUpperCase();
            setPreferredSize(new Dimension(34, 34));
            setMinimumSize(new Dimension(34, 34));
            setMaximumSize(new Dimension(34, 34));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int s = Math.min(getWidth(), getHeight()) - 2;
            g2.setPaint(new GradientPaint(0, 0, new Color(0x3B301E), s, s, new Color(0x1E2636)));
            g2.fill(new Ellipse2D.Float(1, 1, s, s));
            g2.setColor(Theme.ACCENT);
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new Ellipse2D.Float(1, 1, s, s));
            g2.setFont(new Font("SansSerif", Font.BOLD, 14));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(initial, (getWidth() - fm.stringWidth(initial)) / 2, ((getHeight() - fm.getHeight()) / 2) + fm.getAscent());
            g2.dispose();
        }
    }

    static class WaxSealGraphic extends JComponent {
        private final boolean locked;

        WaxSealGraphic(boolean locked) {
            this.locked = locked;
            setPreferredSize(new Dimension(92, 92));
            setMinimumSize(new Dimension(92, 92));
            setMaximumSize(new Dimension(92, 92));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int cx = getWidth() / 2, cy = getHeight() / 2;
            int r = Math.min(getWidth(), getHeight()) / 2 - 6;

            // soft glow
            Color glow = locked ? new Color(212, 175, 106, 40) : new Color(94, 162, 239, 35);
            g2.setColor(glow);
            g2.fill(new Ellipse2D.Float(cx - r - 5, cy - r - 5, (r + 5) * 2, (r + 5) * 2));

            // wax disc
            Color c1 = locked ? new Color(0xD4AF6A) : new Color(0x5EA2EF);
            Color c2 = locked ? new Color(0x7C5E2A) : new Color(0x284D7E);
            g2.setPaint(new GradientPaint(cx - r, cy - r, c1, cx + r, cy + r, c2));
            g2.fill(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));

            // inner embossed ring
            g2.setColor(new Color(255, 255, 255, 70));
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new Ellipse2D.Float(cx - r + 7, cy - r + 7, (r - 7) * 2, (r - 7) * 2));

            // lock or hourglass glyph
            g2.setColor(new Color(0x161922));
            g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (locked) {
                g2.drawArc(cx - 8, cy - 15, 16, 16, 0, 180);
                g2.fill(new RoundRectangle2D.Float(cx - 12, cy - 6, 24, 18, 5, 5));
                g2.setColor(c1);
                g2.fill(new Ellipse2D.Float(cx - 2.5f, cy, 5, 5));
            } else {
                g2.drawLine(cx - 9, cy - 11, cx + 9, cy - 11);
                g2.drawLine(cx - 9, cy + 11, cx + 9, cy + 11);
                g2.drawLine(cx - 8, cy - 11, cx + 8, cy + 11);
                g2.drawLine(cx + 8, cy - 11, cx - 8, cy + 11);
            }
            g2.dispose();
        }
    }

    static class ColorDotButton extends JButton {
        private final Color dot;

        ColorDotButton(Color dot, String tooltip) {
            this.dot = dot;
            setToolTipText(tooltip);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(26, 26));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int s = 14;
            int x = (getWidth() - s) / 2, y = (getHeight() - s) / 2;
            g2.setColor(dot);
            g2.fill(new Ellipse2D.Float(x, y, s, s));
            g2.setColor(new Color(255, 255, 255, 110));
            g2.draw(new Ellipse2D.Float(x, y, s, s));
            g2.dispose();
        }
    }

    static class ModernScrollBarUI extends BasicScrollBarUI {
        @Override protected void configureScrollBarColors() {
            thumbColor = Theme.BORDER_STRONG;
            trackColor = Theme.SURFACE;
        }

        @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
        @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }

        private JButton zeroButton() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            b.setMinimumSize(new Dimension(0, 0));
            b.setMaximumSize(new Dimension(0, 0));
            return b;
        }

        @Override protected void paintTrack(Graphics g, JComponent c, java.awt.Rectangle trackBounds) {
            g.setColor(Theme.SURFACE);
            g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
        }

        @Override protected void paintThumb(Graphics g, JComponent c, java.awt.Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isDragging || isThumbRollover() ? Theme.ACCENT : Theme.BORDER_STRONG);
            g2.fill(new RoundRectangle2D.Float(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8));
            g2.dispose();
        }
    }

    static void styleField(JComponent field) {
        field.setBackground(Theme.SURFACE_ALT);
        field.setForeground(Theme.TEXT);
        field.setFont(new Font("SansSerif", Font.PLAIN, 13));
        if (field instanceof JTextField) {
            ((JTextField) field).setCaretColor(Theme.ACCENT);
        }
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                BorderFactory.createEmptyBorder(8, 11, 8, 11)));
    }

    static void styleCombo(JComboBox<?> cb) {
        cb.setBackground(Theme.SURFACE_ALT);
        cb.setForeground(Theme.TEXT);
        cb.setFont(Theme.FONT_UI);
        cb.setFocusable(false);
        cb.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                super.getListCellRendererComponent(list, value, index, sel, focus);
                setBackground(sel ? Theme.ACCENT_DARK : Theme.SURFACE_ALT);
                setForeground(Theme.TEXT);
                setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                return this;
            }
        });
    }

    static void styleSpinner(JSpinner sp) {
        sp.setBackground(Theme.SURFACE_ALT);
        sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        if (sp.getEditor() instanceof JSpinner.DefaultEditor) {
            JTextField tf = ((JSpinner.DefaultEditor) sp.getEditor()).getTextField();
            tf.setBackground(Theme.SURFACE_ALT);
            tf.setForeground(Theme.TEXT);
            tf.setCaretColor(Theme.ACCENT);
            tf.setFont(Theme.FONT_UI);
            tf.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        }
    }

    static JScrollPane scroll(Component view) {
        JScrollPane sp = new JScrollPane(view);
        styleScrollPane(sp);
        return sp;
    }

    static void styleScrollPane(JScrollPane sp) {
        sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setBackground(Theme.SURFACE);
        JScrollBar v = sp.getVerticalScrollBar();
        v.setUI(new ModernScrollBarUI());
        v.setPreferredSize(new Dimension(10, 0));
        v.setUnitIncrement(16);
        JScrollBar h = sp.getHorizontalScrollBar();
        h.setUI(new ModernScrollBarUI());
        h.setPreferredSize(new Dimension(0, 10));
    }

    static Border paddedBorder(int top, int left, int bottom, int right) {
        return BorderFactory.createEmptyBorder(top, left, bottom, right);
    }
}

// ===== LoginFrame =====

/** Elevated split-card login and sign-up window with mode switcher & password strength meter. */
class LoginFrame extends JFrame {
    private boolean signUpMode = false;

    private final Ui.ModernButton tabLogin = new Ui.ModernButton("Log In", Ui.BtnStyle.PRIMARY, 8, new Insets(7, 16, 7, 16));
    private final Ui.ModernButton tabSignup = new Ui.ModernButton("Create Account", Ui.BtnStyle.GHOST, 8, new Insets(7, 16, 7, 16));

    private final JTextField userField = new JTextField(20);
    private final JPasswordField passField = new JPasswordField(20);
    private final char defaultEcho;
    private final Ui.ModernButton togglePwBtn = new Ui.ModernButton("Show", Ui.BtnStyle.GHOST, 6, new Insets(4, 10, 4, 10));

    private final JPanel signupExtras = new JPanel();
    private final JTextField emailField = new JTextField(20);
    private final JTextField backupField = new JTextField(20);
    private final Ui.ProgressBarView strengthBar = new Ui.ProgressBarView();
    private final JLabel strengthLabel = new JLabel("Password strength: enter at least 6 characters");

    private final Ui.ModernButton submitBtn = new Ui.ModernButton("Log in to Vault", Ui.BtnStyle.PRIMARY, 10, new Insets(11, 18, 11, 18));
    private final JLabel statusMsg = new JLabel(" ");

    LoginFrame() {
        super("Future Self Letter Platform");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(900, 580));
        getContentPane().setBackground(Theme.BG);

        defaultEcho = passField.getEchoChar() == 0 ? '\u2022' : passField.getEchoChar();

        JPanel root = new JPanel(new GridLayout(1, 2, 24, 0));
        root.setBackground(Theme.BG);
        root.setBorder(Ui.paddedBorder(28, 32, 28, 32));

        root.add(buildBrandHero());
        root.add(buildAuthCard());
        setContentPane(root);

        applyMode(false);
        getRootPane().setDefaultButton(submitBtn);
        pack();
        setSize(940, 620);
        setLocationRelativeTo(null);
    }

    private JPanel buildBrandHero() {
        Ui.RoundedPanel hero = new Ui.RoundedPanel(18, new Color(0x161D2B), new Color(0x10141E), Theme.BORDER);
        hero.setLayout(new BoxLayout(hero, BoxLayout.Y_AXIS));
        hero.setBorder(Ui.paddedBorder(36, 32, 32, 32));

        Ui.WaxSealGraphic seal = new Ui.WaxSealGraphic(true);
        seal.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel title = new JLabel("FUTURE / SELF");
        title.setFont(new Font("Serif", Font.BOLD, 34));
        title.setForeground(Theme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel sub = new JLabel("<html><div style='width:320px'>Write letters to the person you are becoming. "
                + "Time-seal your thoughts today and revisit them when the moment arrives.</div></html>");
        sub.setForeground(Theme.MUTED);
        sub.setFont(new Font("SansSerif", Font.PLAIN, 14));
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);

        hero.add(seal);
        hero.add(Box.createVerticalStrut(18));
        hero.add(title);
        hero.add(Box.createVerticalStrut(10));
        hero.add(sub);
        hero.add(Box.createVerticalStrut(28));

        hero.add(featureRow("AES-256-GCM Encrypted", "Letters and photos are encrypted locally using a PBKDF2-derived key."));
        hero.add(Box.createVerticalStrut(12));
        hero.add(featureRow("Time-Lock Sealing", "Once sealed, letters stay unreadable until their scheduled delivery date."));
        hero.add(Box.createVerticalStrut(12));
        hero.add(featureRow("Goals & Reflections", "Track life milestones and write side-by-side replies when letters arrive."));
        hero.add(Box.createVerticalGlue());

        JLabel foot = new JLabel("Local vault: ~/.futureself");
        foot.setForeground(Theme.DIM);
        foot.setFont(Theme.FONT_SMALL);
        foot.setAlignmentX(Component.LEFT_ALIGNMENT);
        hero.add(foot);
        return hero;
    }

    private JPanel featureRow(String head, String desc) {
        Ui.RoundedPanel card = new Ui.RoundedPanel(12, new Color(0x1B2333), Theme.BORDER);
        card.setLayout(new BorderLayout(0, 3));
        card.setBorder(Ui.paddedBorder(10, 14, 10, 14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 68));
        JLabel h = new JLabel("•  " + head);
        h.setForeground(Theme.ACCENT);
        h.setFont(Theme.FONT_BOLD);
        JLabel d = new JLabel("<html>" + desc + "</html>");
        d.setForeground(Theme.MUTED);
        d.setFont(Theme.FONT_SMALL);
        card.add(h, BorderLayout.NORTH);
        card.add(d, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildAuthCard() {
        Ui.RoundedPanel card = new Ui.RoundedPanel(18, Theme.SURFACE, Theme.BORDER);
        card.setLayout(new BorderLayout(0, 16));
        card.setBorder(Ui.paddedBorder(28, 30, 26, 30));

        // Segmented switcher
        Ui.RoundedPanel switcher = new Ui.RoundedPanel(10, Theme.BG, Theme.BORDER);
        switcher.setLayout(new GridLayout(1, 2, 6, 0));
        switcher.setBorder(Ui.paddedBorder(4, 4, 4, 4));
        switcher.add(tabLogin);
        switcher.add(tabSignup);

        tabLogin.addActionListener(e -> applyMode(false));
        tabSignup.addActionListener(e -> applyMode(true));

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));

        Ui.styleField(userField);
        Ui.styleField(passField);
        Ui.styleField(emailField);
        Ui.styleField(backupField);

        JPanel pwRow = new JPanel(new BorderLayout(6, 0));
        pwRow.setOpaque(false);
        pwRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        pwRow.add(passField, BorderLayout.CENTER);
        pwRow.add(togglePwBtn, BorderLayout.EAST);
        togglePwBtn.addActionListener(e -> togglePasswordVisibility());

        passField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateStrength(); }
            @Override public void removeUpdate(DocumentEvent e) { updateStrength(); }
            @Override public void changedUpdate(DocumentEvent e) { updateStrength(); }
        });

        form.add(fieldLabel("Username"));
        form.add(Box.createVerticalStrut(5));
        userField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        form.add(userField);
        form.add(Box.createVerticalStrut(14));

        form.add(fieldLabel("Password"));
        form.add(Box.createVerticalStrut(5));
        form.add(pwRow);

        // Sign-up only block
        signupExtras.setOpaque(false);
        signupExtras.setLayout(new BoxLayout(signupExtras, BoxLayout.Y_AXIS));

        strengthLabel.setFont(Theme.FONT_SMALL);
        strengthLabel.setForeground(Theme.MUTED);
        strengthLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        strengthBar.setAlignmentX(Component.LEFT_ALIGNMENT);

        signupExtras.add(Box.createVerticalStrut(8));
        signupExtras.add(strengthBar);
        signupExtras.add(Box.createVerticalStrut(4));
        signupExtras.add(strengthLabel);
        signupExtras.add(Box.createVerticalStrut(12));

        signupExtras.add(fieldLabel("Delivery Email"));
        signupExtras.add(Box.createVerticalStrut(5));
        emailField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        signupExtras.add(emailField);
        signupExtras.add(Box.createVerticalStrut(12));

        signupExtras.add(fieldLabel("Backup Email (optional)"));
        signupExtras.add(Box.createVerticalStrut(5));
        backupField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        signupExtras.add(backupField);

        form.add(signupExtras);
        form.add(Box.createVerticalStrut(18));

        submitBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        submitBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        submitBtn.addActionListener(e -> authenticate());
        form.add(submitBtn);

        form.add(Box.createVerticalStrut(12));
        statusMsg.setForeground(Theme.DANGER);
        statusMsg.setFont(Theme.FONT_SMALL);
        statusMsg.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(statusMsg);

        card.add(switcher, BorderLayout.NORTH);
        card.add(form, BorderLayout.CENTER);
        return card;
    }

    private JLabel fieldLabel(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(Theme.MUTED);
        l.setFont(Theme.FONT_BOLD);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private void togglePasswordVisibility() {
        boolean hidden = passField.getEchoChar() != 0;
        passField.setEchoChar(hidden ? (char) 0 : defaultEcho);
        togglePwBtn.setText(hidden ? "Hide" : "Show");
    }

    private void updateStrength() {
        char[] pw = passField.getPassword();
        int score = Crypto.passwordStrength(pw);
        Arrays.fill(pw, '\0');
        Color c = score >= 75 ? Theme.SUCCESS : (score >= 45 ? Theme.WARNING : Theme.DANGER);
        String label = score == 0 ? "Enter at least 6 characters"
                : score >= 75 ? "Strong password"
                : score >= 45 ? "Moderate password" : "Weak password";
        strengthBar.setProgress(score, c);
        strengthLabel.setText("Password strength: " + label);
        strengthLabel.setForeground(score == 0 ? Theme.MUTED : c);
    }

    private void applyMode(boolean signUp) {
        this.signUpMode = signUp;
        signupExtras.setVisible(signUp);
        submitBtn.setText(signUp ? "Create Encrypted Vault" : "Log in to Vault");
        statusMsg.setText(" ");
        tabLogin.setButtonStyle(signUp ? Ui.BtnStyle.GHOST : Ui.BtnStyle.PRIMARY);
        tabSignup.setButtonStyle(signUp ? Ui.BtnStyle.PRIMARY : Ui.BtnStyle.GHOST);
        revalidate();
        repaint();
    }

    private void authenticate() {
        statusMsg.setForeground(Theme.ACCENT);
        statusMsg.setText(signUpMode ? "Creating encrypted vault..." : "Unlocking vault...");
        submitBtn.setEnabled(false);
        String u = userField.getText().trim();
        char[] p = passField.getPassword();
        String em = emailField.getText().trim();
        String bk = backupField.getText().trim();

        new SwingWorker<Session, Void>() {
            @Override protected Session doInBackground() throws Exception {
                try {
                    return signUpMode ? Store.signUp(u, p, em, bk) : Store.login(u, p);
                } finally {
                    Arrays.fill(p, '\0');
                }
            }

            @Override protected void done() {
                submitBtn.setEnabled(true);
                try {
                    Session s = get();
                    new MainFrame(s).setVisible(true);
                    dispose();
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    statusMsg.setForeground(Theme.DANGER);
                    statusMsg.setText("<html>" + Mailer.esc(t.getMessage()) + "</html>");
                }
            }
        }.execute();
    }
}

// ===== MainFrame Dashboard =====

/** Modern sidebar-driven dashboard with live search, KPI strip, inspector pane, and goal tracker. */
class MainFrame extends JFrame {
    private final Session session;

    private enum NavFilter { ALL, DRAFT, SCHEDULED, SEALED, DELIVERED, GOALS }
    private NavFilter activeNav = NavFilter.ALL;

    private final Ui.NavButton navAll = new Ui.NavButton("All Letters");
    private final Ui.NavButton navDraft = new Ui.NavButton("Drafts");
    private final Ui.NavButton navScheduled = new Ui.NavButton("Scheduled");
    private final Ui.NavButton navSealed = new Ui.NavButton("Sealed Vault");
    private final Ui.NavButton navDelivered = new Ui.NavButton("Delivered");
    private final Ui.NavButton navGoals = new Ui.NavButton("Goals Tracker");

    private final JTextField searchField = new JTextField();
    private final JComboBox<String> moodFilter = new JComboBox<>(new String[]{
            "All Moods", "Reflection", "Gratitude", "Career", "Milestone", "Pep Talk", "Year in Review"
    });
    private final JComboBox<String> sortCombo = new JComboBox<>(new String[]{
            "Newest First", "Delivery Date", "Title A-Z", "Pinned First"
    });

    // KPI labels
    private final JLabel kpiTotalVal = new JLabel("0");
    private final JLabel kpiTotalSub = new JLabel(" ");
    private final JLabel kpiSealedVal = new JLabel("0");
    private final JLabel kpiSealedSub = new JLabel(" ");
    private final JLabel kpiGoalsVal = new JLabel("0%");
    private final Ui.ProgressBarView kpiGoalsBar = new Ui.ProgressBarView();
    private final JLabel kpiDeliveredVal = new JLabel("0");
    private final JLabel kpiDeliveredSub = new JLabel(" ");

    // Notification banner
    private final Ui.RoundedPanel bannerPanel = new Ui.RoundedPanel(10, new Color(0x1D2C24), Theme.SUCCESS);
    private final JLabel bannerLabel = new JLabel(" ");

    // Center views
    private final CardLayout centerCards = new CardLayout();
    private final JPanel centerStage = new JPanel(centerCards);

    private final DefaultListModel<Letter> listModel = new DefaultListModel<>();
    private final JList<Letter> letterList = new JList<>(listModel);
    private final InspectorPanel inspector;

    // Goals overview panel
    private final JComboBox<String> goalStatusFilter = new JComboBox<>(new String[]{
            "All Statuses", "Achieved", "In progress", "Not reviewed", "Dropped"
    });
    private final DefaultListModel<GoalEntry> goalListModel = new DefaultListModel<>();
    private final JList<GoalEntry> allGoalsList = new JList<>(goalListModel);

    // Sidebar status label
    private final JLabel smtpStatusLabel = new JLabel();

    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "delivery-scheduler");
                t.setDaemon(true);
                return t;
            });
    private final javax.swing.Timer liveClockTimer;
    private String lastSignature = "";

    MainFrame(Session session) {
        super("Future Self Platform - " + session.account.username);
        this.session = session;
        this.inspector = new InspectorPanel();

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(1180, 760));
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setLocationRelativeTo(null);
        getContentPane().setBackground(Theme.BG);

        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setBackground(Theme.BG);
        root.add(buildSidebar(), BorderLayout.WEST);

        JPanel mainArea = new JPanel(new BorderLayout(0, 14));
        mainArea.setBackground(Theme.BG);
        mainArea.setBorder(Ui.paddedBorder(18, 22, 18, 22));

        JPanel topStack = new JPanel();
        topStack.setOpaque(false);
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        topStack.add(buildTopBar());
        topStack.add(Box.createVerticalStrut(12));
        topStack.add(buildBanner());
        topStack.add(buildKpiRow());

        mainArea.add(topStack, BorderLayout.NORTH);
        mainArea.add(buildCenterArea(), BorderLayout.CENTER);
        root.add(mainArea, BorderLayout.CENTER);
        setContentPane(root);

        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                shutdown();
                System.exit(0);
            }
        });

        refresh(true);
        scheduler.scheduleWithFixedDelay(this::tick, 0, 20, TimeUnit.SECONDS);
        liveClockTimer = new javax.swing.Timer(1000, e -> {
            inspector.refreshLiveCountdown();
            if (activeNav == NavFilter.SEALED || activeNav == NavFilter.ALL) {
                letterList.repaint();
            }
        });
        liveClockTimer.start();
    }

    private JPanel buildSidebar() {
        JPanel side = new JPanel(new BorderLayout(0, 14));
        side.setBackground(Theme.SIDEBAR);
        side.setPreferredSize(new Dimension(248, 0));
        side.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.BORDER),
                Ui.paddedBorder(20, 14, 18, 14)));

        // Brand + User Chip
        JPanel brandBox = new JPanel();
        brandBox.setOpaque(false);
        brandBox.setLayout(new BoxLayout(brandBox, BoxLayout.Y_AXIS));

        JLabel brand = new JLabel("FUTURE / SELF");
        brand.setFont(new Font("Serif", Font.BOLD, 21));
        brand.setForeground(Theme.ACCENT);
        brand.setAlignmentX(Component.LEFT_ALIGNMENT);

        Ui.RoundedPanel userCard = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        userCard.setLayout(new BorderLayout(10, 0));
        userCard.setBorder(Ui.paddedBorder(9, 10, 9, 10));
        userCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        userCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
        userCard.add(new Ui.AvatarBadge(session.account.username), BorderLayout.WEST);

        JPanel uText = new JPanel(new GridLayout(2, 1));
        uText.setOpaque(false);
        JLabel uName = new JLabel(session.account.username);
        uName.setFont(Theme.FONT_BOLD);
        JLabel uMail = new JLabel(session.account.email);
        uMail.setFont(Theme.FONT_SMALL);
        uMail.setForeground(Theme.MUTED);
        uText.add(uName);
        uText.add(uMail);
        userCard.add(uText, BorderLayout.CENTER);

        brandBox.add(brand);
        brandBox.add(Box.createVerticalStrut(14));
        brandBox.add(userCard);

        // Navigation Items
        JPanel navList = new JPanel();
        navList.setOpaque(false);
        navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));

        JLabel navHdr = new JLabel("WORKSPACE");
        navHdr.setFont(new Font("SansSerif", Font.BOLD, 10));
        navHdr.setForeground(Theme.DIM);
        navHdr.setBorder(Ui.paddedBorder(4, 10, 6, 0));
        navHdr.setAlignmentX(Component.LEFT_ALIGNMENT);
        navList.add(navHdr);

        navAll.addActionListener(e -> selectNav(NavFilter.ALL));
        navDraft.addActionListener(e -> selectNav(NavFilter.DRAFT));
        navScheduled.addActionListener(e -> selectNav(NavFilter.SCHEDULED));
        navSealed.addActionListener(e -> selectNav(NavFilter.SEALED));
        navDelivered.addActionListener(e -> selectNav(NavFilter.DELIVERED));
        navGoals.addActionListener(e -> selectNav(NavFilter.GOALS));

        for (Ui.NavButton nb : new Ui.NavButton[]{navAll, navDraft, navScheduled, navSealed, navDelivered}) {
            nb.setAlignmentX(Component.LEFT_ALIGNMENT);
            navList.add(nb);
            navList.add(Box.createVerticalStrut(3));
        }

        navList.add(Box.createVerticalStrut(14));
        JLabel insHdr = new JLabel("INSIGHTS");
        insHdr.setFont(new Font("SansSerif", Font.BOLD, 10));
        insHdr.setForeground(Theme.DIM);
        insHdr.setBorder(Ui.paddedBorder(4, 10, 6, 0));
        insHdr.setAlignmentX(Component.LEFT_ALIGNMENT);
        navList.add(insHdr);
        navGoals.setAlignmentX(Component.LEFT_ALIGNMENT);
        navList.add(navGoals);

        // Bottom Vault Security & SMTP Status Card
        Ui.RoundedPanel vaultCard = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        vaultCard.setLayout(new BoxLayout(vaultCard, BoxLayout.Y_AXIS));
        vaultCard.setBorder(Ui.paddedBorder(12, 12, 12, 12));

        JLabel secLbl = new JLabel("Vault: AES-256-GCM Active");
        secLbl.setForeground(Theme.SUCCESS);
        secLbl.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));

        smtpStatusLabel.setFont(Theme.FONT_SMALL);
        updateSmtpStatusLabel();

        Ui.ModernButton smtpBtn = new Ui.ModernButton("Configure SMTP", Ui.BtnStyle.SECONDARY, 8, new Insets(7, 12, 7, 12));
        smtpBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        smtpBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        smtpBtn.addActionListener(e -> {
            new SmtpDialog(this, session.account.email).setVisible(true);
            updateSmtpStatusLabel();
        });

        vaultCard.add(secLbl);
        vaultCard.add(Box.createVerticalStrut(4));
        vaultCard.add(smtpStatusLabel);
        vaultCard.add(Box.createVerticalStrut(10));
        vaultCard.add(smtpBtn);

        side.add(brandBox, BorderLayout.NORTH);
        side.add(navList, BorderLayout.CENTER);
        side.add(vaultCard, BorderLayout.SOUTH);
        updateNavButtons();
        return side;
    }

    private JPanel buildTopBar() {
        JPanel top = new JPanel(new BorderLayout(14, 0));
        top.setOpaque(false);
        top.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));

        // Left: Search + Filters
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        filters.setOpaque(false);

        Ui.styleField(searchField);
        searchField.setPreferredSize(new Dimension(260, 38));
        searchField.setToolTipText("Search letters by title, body, mood, or goals");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refresh(true); }
            @Override public void removeUpdate(DocumentEvent e) { refresh(true); }
            @Override public void changedUpdate(DocumentEvent e) { refresh(true); }
        });

        Ui.RoundedPanel searchWrap = new Ui.RoundedPanel(10, Theme.SURFACE_ALT, Theme.BORDER);
        searchWrap.setLayout(new BorderLayout(6, 0));
        searchWrap.setBorder(Ui.paddedBorder(0, 10, 0, 6));
        JLabel sIcon = new JLabel("Search");
        sIcon.setForeground(Theme.DIM);
        sIcon.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));
        searchField.setBorder(Ui.paddedBorder(7, 4, 7, 4));
        searchWrap.add(sIcon, BorderLayout.WEST);
        searchWrap.add(searchField, BorderLayout.CENTER);

        Ui.styleCombo(moodFilter);
        moodFilter.setPreferredSize(new Dimension(138, 38));
        moodFilter.addActionListener(e -> refresh(true));

        Ui.styleCombo(sortCombo);
        sortCombo.setPreferredSize(new Dimension(142, 38));
        sortCombo.addActionListener(e -> refresh(true));

        filters.add(searchWrap);
        filters.add(moodFilter);
        filters.add(sortCombo);

        // Right: Primary Actions
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);

        Ui.ModernButton newB = new Ui.ModernButton("+ New Letter", Ui.BtnStyle.PRIMARY);
        Ui.ModernButton outboxB = new Ui.ModernButton("Outbox", Ui.BtnStyle.SECONDARY);
        Ui.ModernButton accountB = new Ui.ModernButton("Account", Ui.BtnStyle.SECONDARY);
        Ui.ModernButton logoutB = new Ui.ModernButton("Log Out", Ui.BtnStyle.GHOST);

        newB.addActionListener(e -> newLetter());
        outboxB.addActionListener(e -> new OutboxDialog(this).setVisible(true));
        accountB.addActionListener(e -> openAccountDialog());
        logoutB.addActionListener(e -> logout());

        actions.add(newB);
        actions.add(outboxB);
        actions.add(accountB);
        actions.add(logoutB);

        top.add(filters, BorderLayout.WEST);
        top.add(actions, BorderLayout.EAST);
        return top;
    }

    private JPanel buildBanner() {
        bannerPanel.setLayout(new BorderLayout(10, 0));
        bannerPanel.setBorder(Ui.paddedBorder(9, 14, 9, 10));
        bannerPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        bannerPanel.setVisible(false);

        bannerLabel.setForeground(Theme.TEXT);
        bannerLabel.setFont(Theme.FONT_UI);
        Ui.ModernButton closeBanner = new Ui.ModernButton("Dismiss", Ui.BtnStyle.GHOST, 6, new Insets(4, 10, 4, 10));
        closeBanner.addActionListener(e -> {
            bannerPanel.setVisible(false);
            revalidate();
        });
        bannerPanel.add(bannerLabel, BorderLayout.CENTER);
        bannerPanel.add(closeBanner, BorderLayout.EAST);
        return bannerPanel;
    }

    private JPanel buildKpiRow() {
        JPanel row = new JPanel(new GridLayout(1, 4, 12, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));

        row.add(kpiCard("TOTAL LETTERS", kpiTotalVal, kpiTotalSub, null, Theme.INFO));
        row.add(kpiCard("SEALED CAPSULES", kpiSealedVal, kpiSealedSub, null, Theme.ACCENT));
        row.add(kpiCard("GOALS ACHIEVED", kpiGoalsVal, null, kpiGoalsBar, Theme.SUCCESS));
        row.add(kpiCard("DELIVERED & REPLIES", kpiDeliveredVal, kpiDeliveredSub, null, new Color(0xB388EB)));
        return row;
    }

    private JPanel kpiCard(String title, JLabel val, JLabel sub, Ui.ProgressBarView bar, Color accent) {
        Ui.RoundedPanel card = new Ui.RoundedPanel(14, Theme.SURFACE, Theme.BORDER);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(Ui.paddedBorder(12, 16, 12, 16));

        JLabel t = new JLabel(title);
        t.setFont(new Font("SansSerif", Font.BOLD, 10));
        t.setForeground(Theme.DIM);
        t.setAlignmentX(Component.LEFT_ALIGNMENT);

        val.setFont(new Font("SansSerif", Font.BOLD, 24));
        val.setForeground(accent);
        val.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.add(t);
        card.add(Box.createVerticalStrut(4));
        card.add(val);
        card.add(Box.createVerticalStrut(5));
        if (sub != null) {
            sub.setFont(Theme.FONT_SMALL);
            sub.setForeground(Theme.MUTED);
            sub.setAlignmentX(Component.LEFT_ALIGNMENT);
            card.add(sub);
        }
        if (bar != null) {
            bar.setAlignmentX(Component.LEFT_ALIGNMENT);
            card.add(Box.createVerticalStrut(4));
            card.add(bar);
        }
        return card;
    }

    private JPanel buildCenterArea() {
        // 1. Letters Master-Detail View
        letterList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        letterList.setFixedCellHeight(96);
        letterList.setBackground(Theme.SURFACE);
        letterList.setCellRenderer(new LetterCardRenderer());
        letterList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) inspector.showLetter(letterList.getSelectedValue());
        });
        letterList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) openSelected();
            }
        });

        JScrollPane listScroll = Ui.scroll(letterList);
        Ui.RoundedPanel leftCard = new Ui.RoundedPanel(14, Theme.SURFACE, Theme.BORDER);
        leftCard.setLayout(new BorderLayout());
        leftCard.setBorder(Ui.paddedBorder(6, 6, 6, 6));
        listScroll.setBorder(BorderFactory.createEmptyBorder());
        leftCard.add(listScroll, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCard, inspector);
        split.setResizeWeight(0.56);
        split.setDividerSize(12);
        split.setOpaque(false);
        split.setBorder(BorderFactory.createEmptyBorder());

        // 2. Goals Overview View
        JPanel goalsView = buildGoalsOverview();

        centerStage.setOpaque(false);
        centerStage.add(split, "LETTERS");
        centerStage.add(goalsView, "GOALS");
        return centerStage;
    }

    private JPanel buildGoalsOverview() {
        Ui.RoundedPanel wrap = new Ui.RoundedPanel(14, Theme.SURFACE, Theme.BORDER);
        wrap.setLayout(new BorderLayout(0, 12));
        wrap.setBorder(Ui.paddedBorder(18, 20, 18, 20));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setOpaque(false);
        JLabel title = new JLabel("Life Goals Across Your Letters");
        title.setFont(new Font("SansSerif", Font.BOLD, 18));
        Ui.styleCombo(goalStatusFilter);
        goalStatusFilter.setPreferredSize(new Dimension(170, 36));
        goalStatusFilter.addActionListener(e -> refreshGoalsOverview());
        hdr.add(title, BorderLayout.WEST);
        hdr.add(goalStatusFilter, BorderLayout.EAST);

        allGoalsList.setBackground(Theme.SURFACE);
        allGoalsList.setFixedCellHeight(64);
        allGoalsList.setCellRenderer(new GoalEntryRenderer());
        allGoalsList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    GoalEntry ge = allGoalsList.getSelectedValue();
                    if (ge != null) openLetter(ge.letter);
                }
            }
        });

        JScrollPane sp = Ui.scroll(allGoalsList);
        sp.setBorder(BorderFactory.createEmptyBorder());
        JLabel hint = new JLabel("Double-click any goal to open its letter.");
        hint.setForeground(Theme.DIM);
        hint.setFont(Theme.FONT_SMALL);

        wrap.add(hdr, BorderLayout.NORTH);
        wrap.add(sp, BorderLayout.CENTER);
        wrap.add(hint, BorderLayout.SOUTH);
        return wrap;
    }

    private void selectNav(NavFilter nav) {
        this.activeNav = nav;
        updateNavButtons();
        if (nav == NavFilter.GOALS) {
            refreshGoalsOverview();
            centerCards.show(centerStage, "GOALS");
        } else {
            centerCards.show(centerStage, "LETTERS");
            refresh(true);
        }
    }

    private void updateNavButtons() {
        navAll.setActive(activeNav == NavFilter.ALL);
        navDraft.setActive(activeNav == NavFilter.DRAFT);
        navScheduled.setActive(activeNav == NavFilter.SCHEDULED);
        navSealed.setActive(activeNav == NavFilter.SEALED);
        navDelivered.setActive(activeNav == NavFilter.DELIVERED);
        navGoals.setActive(activeNav == NavFilter.GOALS);
    }

    private void updateSmtpStatusLabel() {
        if (Mailer.isSmtpConfigured()) {
            smtpStatusLabel.setText("Email: SMTP Connected");
            smtpStatusLabel.setForeground(Theme.INFO);
        } else {
            smtpStatusLabel.setText("Email: Local Outbox Only");
            smtpStatusLabel.setForeground(Theme.MUTED);
        }
    }

    private void tick() {
        try {
            List<String> events = session.processDue();
            SwingUtilities.invokeLater(() -> {
                refresh(false);
                if (!events.isEmpty()) {
                    bannerLabel.setText(String.join("  •  ", events));
                    bannerPanel.setVisible(true);
                    revalidate();
                }
            });
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private void refresh(boolean force) {
        long now = System.currentTimeMillis();
        List<Letter> all = session.snapshot();
        StringBuilder sig = new StringBuilder();
        for (Letter l : all) {
            sig.append(l.id).append(l.category(now)).append(l.title).append(l.deliverAt)
               .append(l.reply == null ? 0 : l.reply.length()).append(l.pinned).append(l.safeMood());
        }
        if (!force && sig.toString().equals(lastSignature)) return;
        lastSignature = sig.toString();

        int cDraft = 0, cSched = 0, cSeal = 0, cDeliv = 0;
        int goalsTotal = 0, goalsDone = 0, repliedCount = 0;
        long nearestSeal = Long.MAX_VALUE;

        for (Letter l : all) {
            Category c = l.category(now);
            switch (c) {
                case DRAFT: cDraft++; break;
                case SCHEDULED: cSched++; break;
                case SEALED:
                    cSeal++;
                    if (l.deliverAt > now && l.deliverAt < nearestSeal) nearestSeal = l.deliverAt;
                    break;
                case DELIVERED:
                    cDeliv++;
                    if (l.reply != null && !l.reply.trim().isEmpty()) repliedCount++;
                    for (Goal g : l.goals) {
                        goalsTotal++;
                        if (g.status == GoalStatus.ACHIEVED) goalsDone++;
                    }
                    break;
            }
        }

        navAll.setBadgeCount(all.size());
        navDraft.setBadgeCount(cDraft);
        navScheduled.setBadgeCount(cSched);
        navSealed.setBadgeCount(cSeal);
        navDelivered.setBadgeCount(cDeliv);
        int allGoalsCount = 0;
        for (Letter l : all) allGoalsCount += l.goals.size();
        navGoals.setBadgeCount(allGoalsCount);

        kpiTotalVal.setText(String.valueOf(all.size()));
        kpiTotalSub.setText(cDraft + " drafts, " + cSched + " scheduled");
        kpiSealedVal.setText(String.valueOf(cSeal));
        kpiSealedSub.setText(nearestSeal == Long.MAX_VALUE ? "No sealed letters yet"
                : "Next opens in " + Fmt.countdown(nearestSeal - now));
        int pct = goalsTotal == 0 ? 0 : (100 * goalsDone / goalsTotal);
        kpiGoalsVal.setText(goalsTotal == 0 ? "—" : pct + "% (" + goalsDone + "/" + goalsTotal + ")");
        kpiGoalsBar.setProgress(pct, Theme.SUCCESS);
        kpiDeliveredVal.setText(String.valueOf(cDeliv));
        kpiDeliveredSub.setText(repliedCount + " with written reflections");

        // Filter & Sort list
        String q = searchField.getText().trim().toLowerCase();
        String moodSel = (String) moodFilter.getSelectedItem();

        List<Letter> filtered = new ArrayList<>();
        for (Letter l : all) {
            Category c = l.category(now);
            if (activeNav == NavFilter.DRAFT && c != Category.DRAFT) continue;
            if (activeNav == NavFilter.SCHEDULED && c != Category.SCHEDULED) continue;
            if (activeNav == NavFilter.SEALED && c != Category.SEALED) continue;
            if (activeNav == NavFilter.DELIVERED && c != Category.DELIVERED) continue;
            if (moodSel != null && !"All Moods".equals(moodSel) && !moodSel.equalsIgnoreCase(l.safeMood())) continue;
            if (!q.isEmpty()) {
                boolean match = l.toString().toLowerCase().contains(q)
                        || l.safeMood().toLowerCase().contains(q);
                if (!match && c != Category.SEALED) {
                    match = l.plainText().toLowerCase().contains(q);
                }
                if (!match) {
                    for (Goal g : l.goals) {
                        if (g.text.toLowerCase().contains(q)) { match = true; break; }
                    }
                }
                if (!match) continue;
            }
            filtered.add(l);
        }

        String sortSel = (String) sortCombo.getSelectedItem();
        if ("Title A-Z".equals(sortSel)) {
            filtered.sort(Comparator.comparing(l -> l.toString().toLowerCase()));
        } else if ("Delivery Date".equals(sortSel)) {
            filtered.sort(Comparator.comparingLong(l -> l.deliverAt == 0 ? Long.MAX_VALUE : l.deliverAt));
        } else if ("Pinned First".equals(sortSel)) {
            filtered.sort(Comparator.comparing((Letter l) -> !l.pinned)
                    .thenComparing(Comparator.comparingLong((Letter l) -> l.state == LetterState.DRAFT ? l.createdAt : l.deliverAt).reversed()));
        } else {
            filtered.sort(Comparator.comparingLong((Letter l) -> l.state == LetterState.DRAFT ? l.createdAt : l.deliverAt).reversed());
        }

        Letter prevSel = letterList.getSelectedValue();
        listModel.clear();
        for (Letter l : filtered) listModel.addElement(l);
        if (prevSel != null && filtered.contains(prevSel)) {
            letterList.setSelectedValue(prevSel, true);
        } else if (!filtered.isEmpty()) {
            letterList.setSelectedIndex(0);
        } else {
            inspector.showLetter(null);
        }
        if (activeNav == NavFilter.GOALS) refreshGoalsOverview();
    }

    private void refreshGoalsOverview() {
        goalListModel.clear();
        String filter = (String) goalStatusFilter.getSelectedItem();
        for (Letter l : session.snapshot()) {
            for (Goal g : l.goals) {
                if ("All Statuses".equals(filter) || g.status.toString().equals(filter)) {
                    goalListModel.addElement(new GoalEntry(l, g));
                }
            }
        }
    }

    private void newLetter() {
        new EditorDialog(this, session, new Letter()).setVisible(true);
        refresh(true);
    }

    private void openSelected() {
        Letter l = letterList.getSelectedValue();
        if (l != null) openLetter(l);
    }

    private void openLetter(Letter l) {
        if (l == null) return;
        switch (l.category(System.currentTimeMillis())) {
            case DRAFT:
            case SCHEDULED:
                new EditorDialog(this, session, l).setVisible(true);
                break;
            case SEALED:
                JOptionPane.showMessageDialog(this,
                        "\"" + l + "\" is time-sealed.\n\nIt will be delivered on " + Fmt.dateTime(l.deliverAt)
                                + " (" + Fmt.countdown(l.deliverAt - System.currentTimeMillis()) + " remaining).\n\n"
                                + "Its contents stay locked until delivery.",
                        "Time-Sealed Letter", JOptionPane.INFORMATION_MESSAGE);
                break;
            case DELIVERED:
                new ReviewDialog(this, session, l).setVisible(true);
                break;
        }
        refresh(true);
    }

    private void deleteLetter(Letter l) {
        if (l == null) return;
        String extra = l.category(System.currentTimeMillis()) == Category.SEALED
                ? "\nThis letter is sealed and will never be delivered if you delete it." : "";
        if (JOptionPane.showConfirmDialog(this, "Delete \"" + l + "\"?" + extra, "Confirm Delete",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) {
            session.delete(l);
            refresh(true);
        }
    }

    private void exportLetter(Letter l) {
        if (l == null) return;
        if (l.category(System.currentTimeMillis()) == Category.SEALED) {
            JOptionPane.showMessageDialog(this, "Sealed letters cannot be exported before delivery.", "Sealed", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        String safe = l.toString().replaceAll("[^A-Za-z0-9._-]", "_");
        fc.setSelectedFile(new File(safe + ".html"));
        fc.setFileFilter(new FileNameExtensionFilter("HTML Keepsake (*.html) or Text (*.txt)", "html", "txt"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            if (f.getName().toLowerCase().endsWith(".txt")) Session.exportText(l, f.toPath());
            else Session.exportHtml(l, f.toPath());
            bannerLabel.setText("Exported \"" + l + "\" to " + f.getName());
            bannerPanel.setVisible(true);
            revalidate();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openAccountDialog() {
        new AccountDialog(this, session).setVisible(true);
        refresh(true);
    }

    private void shutdown() {
        liveClockTimer.stop();
        scheduler.shutdownNow();
        session.save();
    }

    private void logout() {
        shutdown();
        dispose();
        new LoginFrame().setVisible(true);
    }

    // ---- Inner Renderer & Inspector Classes ----

    private static final class GoalEntry {
        final Letter letter;
        final Goal goal;
        GoalEntry(Letter l, Goal g) { this.letter = l; this.goal = g; }
    }

    private static class GoalEntryRenderer implements javax.swing.ListCellRenderer<GoalEntry> {
        private final Ui.RoundedPanel card = new Ui.RoundedPanel(10, Theme.SURFACE_ALT, Theme.BORDER);
        private final JLabel textLbl = new JLabel();
        private final JLabel metaLbl = new JLabel();
        private final Ui.PillBadge statusPill = new Ui.PillBadge("PENDING", Theme.MUTED);

        GoalEntryRenderer() {
            card.setLayout(new BorderLayout(12, 0));
            card.setBorder(Ui.paddedBorder(10, 14, 10, 14));
            JPanel left = new JPanel(new GridLayout(2, 1, 0, 3));
            left.setOpaque(false);
            textLbl.setFont(Theme.FONT_BOLD);
            textLbl.setForeground(Theme.TEXT);
            metaLbl.setFont(Theme.FONT_SMALL);
            metaLbl.setForeground(Theme.MUTED);
            left.add(textLbl);
            left.add(metaLbl);
            card.add(left, BorderLayout.CENTER);
            card.add(statusPill, BorderLayout.EAST);
        }

        @Override public Component getListCellRendererComponent(JList<? extends GoalEntry> list, GoalEntry value,
                                                                int index, boolean isSelected, boolean cellHasFocus) {
            textLbl.setText(value.goal.text);
            metaLbl.setText("From letter: " + value.letter.toString() + "  •  " + Fmt.date(value.letter.createdAt));
            statusPill.setPill(value.goal.status.toString().toUpperCase(), Theme.goalColor(value.goal.status));
            card.setColors(isSelected ? Theme.SURFACE_HOVER : Theme.SURFACE_ALT,
                    isSelected ? Theme.ACCENT : Theme.BORDER);
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setBackground(Theme.SURFACE);
            wrap.setBorder(Ui.paddedBorder(4, 4, 4, 4));
            wrap.add(card, BorderLayout.CENTER);
            return wrap;
        }
    }

    private static class LetterCardRenderer implements javax.swing.ListCellRenderer<Letter> {
        private final JPanel outer = new JPanel(new BorderLayout());
        private final Ui.RoundedPanel card = new Ui.RoundedPanel(12, Theme.SURFACE_ALT, Theme.BORDER);
        private final JLabel titleLbl = new JLabel();
        private final JLabel subLbl = new JLabel();
        private final JLabel metaLbl = new JLabel();
        private final Ui.PillBadge catPill = new Ui.PillBadge("DRAFT", Theme.INFO);
        private final Ui.PillBadge moodPill = new Ui.PillBadge("Reflection", Theme.MUTED);

        LetterCardRenderer() {
            outer.setBackground(Theme.SURFACE);
            outer.setBorder(Ui.paddedBorder(4, 6, 4, 6));
            card.setLayout(new BorderLayout(0, 5));
            card.setBorder(Ui.paddedBorder(10, 14, 10, 14));

            JPanel top = new JPanel(new BorderLayout(8, 0));
            top.setOpaque(false);
            titleLbl.setFont(new Font("SansSerif", Font.BOLD, 14));
            titleLbl.setForeground(Theme.TEXT);

            JPanel pills = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            pills.setOpaque(false);
            pills.add(moodPill);
            pills.add(catPill);
            top.add(titleLbl, BorderLayout.CENTER);
            top.add(pills, BorderLayout.EAST);

            subLbl.setFont(Theme.FONT_UI);
            subLbl.setForeground(Theme.MUTED);
            metaLbl.setFont(Theme.FONT_SMALL);
            metaLbl.setForeground(Theme.DIM);

            card.add(top, BorderLayout.NORTH);
            card.add(subLbl, BorderLayout.CENTER);
            card.add(metaLbl, BorderLayout.SOUTH);
            outer.add(card, BorderLayout.CENTER);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Letter> list, Letter l, int index,
                                                                boolean sel, boolean focus) {
            long now = System.currentTimeMillis();
            Category cat = l.category(now);
            titleLbl.setText((l.pinned ? "★ " : "") + l.toString());
            catPill.setPill(Theme.categoryLabel(cat), Theme.categoryColor(cat));
            moodPill.setPill(l.safeMood(), Theme.MUTED);

            switch (cat) {
                case DRAFT:
                    subLbl.setText(l.preview(72));
                    metaLbl.setText("Last edited " + Fmt.dateTime(l.createdAt) + "  •  " + l.wordCount() + " words");
                    break;
                case SCHEDULED:
                    subLbl.setText(l.preview(72));
                    metaLbl.setText("Delivers " + Fmt.dateTime(l.deliverAt) + "  •  Editable until " + Fmt.dateTime(l.lockAt));
                    break;
                case SEALED:
                    subLbl.setText("Contents sealed by time-lock until delivery date.");
                    metaLbl.setText("Unlocks " + Fmt.dateTime(l.deliverAt) + "  •  " + Fmt.countdown(l.deliverAt - now) + " left");
                    break;
                default:
                    long done = l.goals.stream().filter(g -> g.status == GoalStatus.ACHIEVED).count();
                    String gTxt = l.goals.isEmpty() ? "No goals" : "Goals " + done + "/" + l.goals.size();
                    String rTxt = (l.reply == null || l.reply.trim().isEmpty()) ? "No reply yet" : "Reflection saved";
                    subLbl.setText(l.preview(72));
                    metaLbl.setText("Delivered " + Fmt.date(l.deliveredAt) + "  •  " + gTxt + "  •  " + rTxt);
            }

            card.setColors(sel ? new Color(0x232C3E) : Theme.SURFACE_ALT, sel ? Theme.ACCENT : Theme.BORDER);
            return outer;
        }
    }

    /** Right-hand contextual preview & action panel inside MainFrame. */
    private class InspectorPanel extends Ui.RoundedPanel {
        private Letter current;
        private JLabel sealedCountdownLbl;

        InspectorPanel() {
            super(14, Theme.SURFACE, Theme.BORDER);
            setLayout(new BorderLayout());
            setBorder(Ui.paddedBorder(20, 22, 20, 22));
            showLetter(null);
        }

        void showLetter(Letter l) {
            this.current = l;
            this.sealedCountdownLbl = null;
            removeAll();

            if (l == null) {
                JPanel empty = new JPanel();
                empty.setOpaque(false);
                empty.setLayout(new BoxLayout(empty, BoxLayout.Y_AXIS));
                empty.add(Box.createVerticalGlue());
                JLabel h = new JLabel("Select a letter to inspect");
                h.setFont(new Font("SansSerif", Font.BOLD, 16));
                h.setForeground(Theme.MUTED);
                h.setAlignmentX(Component.CENTER_ALIGNMENT);
                JLabel s = new JLabel("Or click '+ New Letter' to write to your future self.");
                s.setFont(Theme.FONT_UI);
                s.setForeground(Theme.DIM);
                s.setAlignmentX(Component.CENTER_ALIGNMENT);
                empty.add(h);
                empty.add(Box.createVerticalStrut(6));
                empty.add(s);
                empty.add(Box.createVerticalGlue());
                add(empty, BorderLayout.CENTER);
                revalidate();
                repaint();
                return;
            }

            long now = System.currentTimeMillis();
            Category cat = l.category(now);

            // Header
            JPanel hdr = new JPanel(new BorderLayout(0, 8));
            hdr.setOpaque(false);
            JPanel badges = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            badges.setOpaque(false);
            badges.add(new Ui.PillBadge(Theme.categoryLabel(cat), Theme.categoryColor(cat)));
            badges.add(new Ui.PillBadge(l.safeMood(), Theme.MUTED));
            if (!l.attachments.isEmpty()) {
                badges.add(new Ui.PillBadge(l.attachments.size() + " photo(s)", Theme.INFO));
            }

            Ui.ModernButton pinBtn = new Ui.ModernButton(l.pinned ? "★ Pinned" : "☆ Pin", Ui.BtnStyle.GHOST, 8, new Insets(4, 10, 4, 10));
            pinBtn.addActionListener(e -> {
                l.pinned = !l.pinned;
                session.save();
                refresh(true);
            });
            JPanel topBadges = new JPanel(new BorderLayout());
            topBadges.setOpaque(false);
            topBadges.add(badges, BorderLayout.WEST);
            topBadges.add(pinBtn, BorderLayout.EAST);

            JLabel title = new JLabel("<html>" + Mailer.esc(l.toString()) + "</html>");
            title.setFont(new Font("Serif", Font.BOLD, 24));
            title.setForeground(Theme.TEXT);

            JLabel dates = new JLabel("Created " + Fmt.dateTime(l.createdAt)
                    + (l.deliverAt > 0 ? "   •   Delivers " + Fmt.dateTime(l.deliverAt) : ""));
            dates.setFont(Theme.FONT_SMALL);
            dates.setForeground(Theme.MUTED);

            hdr.add(topBadges, BorderLayout.NORTH);
            hdr.add(title, BorderLayout.CENTER);
            hdr.add(dates, BorderLayout.SOUTH);
            add(hdr, BorderLayout.NORTH);

            // Center body depending on state
            if (cat == Category.SEALED) {
                JPanel vault = new JPanel();
                vault.setOpaque(false);
                vault.setLayout(new BoxLayout(vault, BoxLayout.Y_AXIS));
                vault.add(Box.createVerticalGlue());

                Ui.WaxSealGraphic seal = new Ui.WaxSealGraphic(true);
                seal.setAlignmentX(Component.CENTER_ALIGNMENT);
                JLabel lockedH = new JLabel("Time-Locked Vault");
                lockedH.setFont(new Font("SansSerif", Font.BOLD, 18));
                lockedH.setForeground(Theme.ACCENT);
                lockedH.setAlignmentX(Component.CENTER_ALIGNMENT);

                sealedCountdownLbl = new JLabel(Fmt.countdownDetailed(l.deliverAt - now));
                sealedCountdownLbl.setFont(new Font("Monospaced", Font.BOLD, 24));
                sealedCountdownLbl.setForeground(Theme.TEXT);
                sealedCountdownLbl.setAlignmentX(Component.CENTER_ALIGNMENT);

                JLabel note = new JLabel("<html><center style='width:320px'>This letter was sealed on "
                        + Fmt.dateTime(l.lockAt) + ".<br>It stays encrypted and unreadable until it is emailed to "
                        + Mailer.esc(session.account.email) + ".</center></html>");
                note.setForeground(Theme.MUTED);
                note.setFont(Theme.FONT_UI);
                note.setAlignmentX(Component.CENTER_ALIGNMENT);

                vault.add(seal);
                vault.add(Box.createVerticalStrut(12));
                vault.add(lockedH);
                vault.add(Box.createVerticalStrut(8));
                vault.add(sealedCountdownLbl);
                vault.add(Box.createVerticalStrut(10));
                vault.add(note);
                vault.add(Box.createVerticalGlue());
                add(vault, BorderLayout.CENTER);
            } else {
                JPanel center = new JPanel(new BorderLayout(0, 12));
                center.setOpaque(false);
                center.setBorder(Ui.paddedBorder(14, 0, 14, 0));

                JEditorPane preview = new JEditorPane("text/html",
                        l.html.isEmpty() ? "<html><body style='font-family:serif;color:#777'><i>No body written yet.</i></body></html>" : l.html);
                preview.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
                preview.setEditable(false);
                preview.setBackground(Theme.PAPER);
                preview.setForeground(Theme.PAPER_TEXT);
                preview.setCaretPosition(0);

                JScrollPane sp = Ui.scroll(preview);
                sp.setBorder(BorderFactory.createLineBorder(Theme.PAPER_BORDER));
                center.add(sp, BorderLayout.CENTER);

                if (!l.goals.isEmpty()) {
                    Ui.RoundedPanel gp = new Ui.RoundedPanel(10, Theme.SURFACE_ALT, Theme.BORDER);
                    gp.setLayout(new BoxLayout(gp, BoxLayout.Y_AXIS));
                    gp.setBorder(Ui.paddedBorder(10, 12, 10, 12));
                    JLabel gh = new JLabel("GOALS (" + l.goals.size() + ")");
                    gh.setFont(new Font("SansSerif", Font.BOLD, 10));
                    gh.setForeground(Theme.ACCENT);
                    gp.add(gh);
                    gp.add(Box.createVerticalStrut(4));
                    int shown = 0;
                    for (Goal g : l.goals) {
                        if (shown++ == 4) {
                            JLabel more = new JLabel("+ " + (l.goals.size() - 4) + " more...");
                            more.setForeground(Theme.DIM);
                            more.setFont(Theme.FONT_SMALL);
                            gp.add(more);
                            break;
                        }
                        JLabel gl = new JLabel("• " + g.text + (cat == Category.DELIVERED ? "  [" + g.status + "]" : ""));
                        gl.setForeground(cat == Category.DELIVERED ? Theme.goalColor(g.status) : Theme.TEXT);
                        gl.setFont(Theme.FONT_SMALL);
                        gp.add(gl);
                    }
                    center.add(gp, BorderLayout.SOUTH);
                }
                add(center, BorderLayout.CENTER);
            }

            // Footer Actions
            JPanel foot = new JPanel(new BorderLayout());
            foot.setOpaque(false);
            JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            leftBtns.setOpaque(false);
            if (cat == Category.DRAFT || cat == Category.SCHEDULED) {
                Ui.ModernButton editBtn = new Ui.ModernButton("Edit Letter", Ui.BtnStyle.PRIMARY);
                editBtn.addActionListener(e -> openLetter(l));
                leftBtns.add(editBtn);
            } else if (cat == Category.DELIVERED) {
                Ui.ModernButton revBtn = new Ui.ModernButton("Open Review & Reply", Ui.BtnStyle.PRIMARY);
                revBtn.addActionListener(e -> openLetter(l));
                leftBtns.add(revBtn);
            }
            if (cat != Category.SEALED) {
                Ui.ModernButton expBtn = new Ui.ModernButton("Export", Ui.BtnStyle.SECONDARY);
                expBtn.addActionListener(e -> exportLetter(l));
                leftBtns.add(expBtn);
            }

            Ui.ModernButton delBtn = new Ui.ModernButton("Delete", Ui.BtnStyle.DANGER);
            delBtn.addActionListener(e -> deleteLetter(l));
            foot.add(leftBtns, BorderLayout.WEST);
            foot.add(delBtn, BorderLayout.EAST);
            add(foot, BorderLayout.SOUTH);

            revalidate();
            repaint();
        }

        void refreshLiveCountdown() {
            if (current != null && sealedCountdownLbl != null) {
                long rem = current.deliverAt - System.currentTimeMillis();
                sealedCountdownLbl.setText(Fmt.countdownDetailed(rem));
            }
        }
    }
}

// ===== EditorDialog =====

/** Rich-text studio editor with Undo/Redo, writing prompts, mood tags, thumbnails & schedule presets. */
class EditorDialog extends JDialog {
    private static final long DAY = 24L * 3600 * 1000;
    private static final long MAX_PHOTO = 5L * 1024 * 1024;
    private static final String[] PROMPTS = {
            "What challenge are you facing right now, and how do you hope you handled it?",
            "Describe a small ordinary moment from this week that you never want to forget.",
            "What are three things you are genuinely grateful for today?",
            "If you could give your future self one piece of honest advice, what would it be?",
            "What habit or fear do you hope you have outgrown by the time this letter arrives?"
    };

    private final Session session;
    private final Letter letter;
    private final JTextField titleField = new JTextField();
    private final JComboBox<String> moodCombo = new JComboBox<>(new String[]{
            "Reflection", "Gratitude", "Career", "Milestone", "Pep Talk", "Year in Review"
    });
    private final JTextPane pane = new JTextPane();
    private final UndoManager undoManager = new UndoManager();

    private final DefaultListModel<String> goalModel = new DefaultListModel<>();
    private final DefaultListModel<Attachment> photoModel = new DefaultListModel<>();
    private final Map<Attachment, ImageIcon> thumbCache = new IdentityHashMap<>();
    private final JSpinner deliverSp = dateSpinner(new Date(System.currentTimeMillis() + 365 * DAY));
    private final JSpinner lockSp = dateSpinner(new Date(System.currentTimeMillis() + 364 * DAY));
    private final JLabel statusLabel = new JLabel(" ");
    private final JLabel wordCountLabel = new JLabel("0 words  •  0 chars");
    private final javax.swing.Timer autosave;
    private int promptIndex = 0;

    EditorDialog(Frame owner, Session session, Letter letter) {
        super(owner, "Compose Letter to Your Future Self", true);
        this.session = session;
        this.letter = letter;

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setSize(1240, 820);
        setMinimumSize(new Dimension(1020, 700));
        setLocationRelativeTo(owner);
        getContentPane().setBackground(Theme.BG);

        titleField.setText(letter.title);
        Ui.styleField(titleField);
        titleField.setFont(new Font("Serif", Font.BOLD, 18));

        Ui.styleCombo(moodCombo);
        moodCombo.setSelectedItem(letter.safeMood());

        pane.setContentType("text/html");
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setBackground(Theme.PAPER);
        pane.setForeground(Theme.PAPER_TEXT);
        pane.setCaretColor(new Color(0x6D5324));
        pane.setBorder(Ui.paddedBorder(22, 26, 22, 26));
        pane.setText(letter.html == null || letter.html.isEmpty()
                ? "<html><body style='font-family:serif;font-size:14pt;color:#23252C'></body></html>"
                : letter.html);
        pane.getDocument().addUndoableEditListener(e -> undoManager.addEdit(e.getEdit()));
        pane.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateCounts(); }
            @Override public void removeUpdate(DocumentEvent e) { updateCounts(); }
            @Override public void changedUpdate(DocumentEvent e) { updateCounts(); }
        });
        bindUndoKeys();

        for (Goal g : letter.goals) goalModel.addElement(g.text);
        for (Attachment a : letter.attachments) photoModel.addElement(a);
        if (letter.state == LetterState.SCHEDULED) {
            deliverSp.setValue(new Date(letter.deliverAt));
            lockSp.setValue(new Date(letter.lockAt));
        }

        JPanel root = new JPanel(new BorderLayout(14, 12));
        root.setBackground(Theme.BG);
        root.setBorder(Ui.paddedBorder(14, 16, 12, 16));

        root.add(buildLeftStudio(), BorderLayout.CENTER);
        root.add(buildRightSidebar(), BorderLayout.EAST);
        root.add(buildBottomBar(), BorderLayout.SOUTH);
        setContentPane(root);

        updateCounts();
        autosave = new javax.swing.Timer(10_000, e -> {
            if (hasContent()) {
                persist();
                statusLabel.setText("Draft autosaved at " + now());
            }
        });
        autosave.start();
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { closeAndSave(); }
        });
    }

    private void bindUndoKeys() {
        pane.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, Toolkit.getDefaultToolkit().getMenuShortcutKeyMask()), "undo");
        pane.getActionMap().put("undo", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (undoManager.canUndo()) undoManager.undo(); }
        });
        pane.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_Y, Toolkit.getDefaultToolkit().getMenuShortcutKeyMask()), "redo");
        pane.getActionMap().put("redo", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { if (undoManager.canRedo()) undoManager.redo(); }
        });
    }

    private JPanel buildLeftStudio() {
        JPanel left = new JPanel(new BorderLayout(0, 10));
        left.setOpaque(false);

        // Title + Mood + Prompt header card
        Ui.RoundedPanel headCard = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        headCard.setLayout(new BorderLayout(0, 10));
        headCard.setBorder(Ui.paddedBorder(12, 14, 10, 14));

        JPanel titleRow = new JPanel(new BorderLayout(10, 0));
        titleRow.setOpaque(false);
        JLabel tLbl = new JLabel("Title");
        tLbl.setForeground(Theme.MUTED);
        tLbl.setFont(Theme.FONT_BOLD);
        titleRow.add(tLbl, BorderLayout.WEST);
        titleRow.add(titleField, BorderLayout.CENTER);

        JPanel rightMeta = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightMeta.setOpaque(false);
        moodCombo.setPreferredSize(new Dimension(140, 36));
        Ui.ModernButton promptBtn = new Ui.ModernButton("Inspire Me", Ui.BtnStyle.SECONDARY, 8, new Insets(7, 12, 7, 12));
        promptBtn.setToolTipText("Insert a reflective writing prompt");
        promptBtn.addActionListener(e -> insertPrompt());
        rightMeta.add(moodCombo);
        rightMeta.add(promptBtn);
        titleRow.add(rightMeta, BorderLayout.EAST);

        headCard.add(titleRow, BorderLayout.NORTH);
        headCard.add(buildToolbar(), BorderLayout.SOUTH);

        JScrollPane editorScroll = Ui.scroll(pane);
        editorScroll.setBorder(BorderFactory.createLineBorder(Theme.PAPER_BORDER));
        editorScroll.getViewport().setBackground(Theme.PAPER);

        left.add(headCard, BorderLayout.NORTH);
        left.add(editorScroll, BorderLayout.CENTER);
        return left;
    }

    private JPanel buildToolbar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        bar.setOpaque(false);

        Ui.ModernButton undoB = new Ui.ModernButton("↶", Ui.BtnStyle.GHOST, 6, new Insets(4, 8, 4, 8));
        undoB.setToolTipText("Undo (Ctrl+Z)");
        undoB.addActionListener(e -> { if (undoManager.canUndo()) undoManager.undo(); pane.requestFocusInWindow(); });
        Ui.ModernButton redoB = new Ui.ModernButton("↷", Ui.BtnStyle.GHOST, 6, new Insets(4, 8, 4, 8));
        redoB.setToolTipText("Redo (Ctrl+Y)");
        redoB.addActionListener(e -> { if (undoManager.canRedo()) undoManager.redo(); pane.requestFocusInWindow(); });

        bar.add(undoB);
        bar.add(redoB);
        bar.add(sep());

        bar.add(kitBtn(new StyledEditorKit.BoldAction(), "B", Font.BOLD, "Bold"));
        bar.add(kitBtn(new StyledEditorKit.ItalicAction(), "I", Font.ITALIC, "Italic"));
        bar.add(kitBtn(new StyledEditorKit.UnderlineAction(), "U", Font.PLAIN, "Underline"));

        Ui.ModernButton strikeB = new Ui.ModernButton("S", Ui.BtnStyle.GHOST, 6, new Insets(4, 9, 4, 9));
        strikeB.setToolTipText("Strikethrough");
        strikeB.addActionListener(e -> toggleStrike());
        bar.add(strikeB);
        bar.add(sep());

        bar.add(kitBtn(new StyledEditorKit.AlignmentAction("Left", StyleConstants.ALIGN_LEFT), "≡L", Font.PLAIN, "Align Left"));
        bar.add(kitBtn(new StyledEditorKit.AlignmentAction("Center", StyleConstants.ALIGN_CENTER), "≡C", Font.PLAIN, "Align Center"));
        bar.add(kitBtn(new StyledEditorKit.AlignmentAction("Right", StyleConstants.ALIGN_RIGHT), "≡R", Font.PLAIN, "Align Right"));
        bar.add(sep());

        JComboBox<String> fontBox = new JComboBox<>(new String[]{"Serif", "SansSerif", "Monospaced"});
        Ui.styleCombo(fontBox);
        fontBox.setPreferredSize(new Dimension(108, 28));
        fontBox.addActionListener(e -> {
            pane.requestFocusInWindow();
            String fam = (String) fontBox.getSelectedItem();
            new StyledEditorKit.FontFamilyAction("fam", fam)
                    .actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, "fam"));
        });
        bar.add(fontBox);

        JComboBox<Integer> sizeBox = new JComboBox<>(new Integer[]{11, 12, 14, 16, 18, 22, 26});
        Ui.styleCombo(sizeBox);
        sizeBox.setSelectedItem(14);
        sizeBox.setPreferredSize(new Dimension(62, 28));
        sizeBox.addActionListener(e -> {
            pane.requestFocusInWindow();
            new StyledEditorKit.FontSizeAction("size", (Integer) sizeBox.getSelectedItem())
                    .actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, "size"));
        });
        bar.add(sizeBox);
        bar.add(sep());

        Object[][] colors = {
                {"Ink Black", new Color(0x23252C)},
                {"Deep Navy", new Color(0x1F4E9E)},
                {"Forest", new Color(0x1E7B3A)},
                {"Crimson", new Color(0xB00020)},
                {"Amber Gold", new Color(0x996B1D)}
        };
        for (Object[] c : colors) {
            Ui.ColorDotButton dot = new Ui.ColorDotButton((Color) c[1], "Text color: " + c[0]);
            dot.addActionListener(e -> {
                pane.requestFocusInWindow();
                new StyledEditorKit.ForegroundAction("fg", (Color) c[1])
                        .actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, "fg"));
            });
            bar.add(dot);
        }
        return bar;
    }

    private Component sep() {
        JLabel s = new JLabel("|");
        s.setForeground(Theme.BORDER_STRONG);
        s.setBorder(Ui.paddedBorder(0, 4, 0, 4));
        return s;
    }

    private JButton kitBtn(Action a, String label, int style, String tip) {
        Ui.ModernButton b = new Ui.ModernButton(label, Ui.BtnStyle.GHOST, 6, new Insets(4, 9, 4, 9));
        b.setToolTipText(tip);
        b.setFont(new Font("SansSerif", style, 12));
        b.addActionListener(e -> {
            pane.requestFocusInWindow();
            a.actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, label));
        });
        return b;
    }

    private void toggleStrike() {
        pane.requestFocusInWindow();
        MutableAttributeSet attrs = pane.getInputAttributes();
        boolean cur = StyleConstants.isStrikeThrough(attrs);
        SimpleAttributeSet sas = new SimpleAttributeSet();
        StyleConstants.setStrikeThrough(sas, !cur);
        pane.setCharacterAttributes(sas, false);
    }

    private void insertPrompt() {
        String p = PROMPTS[promptIndex % PROMPTS.length];
        promptIndex++;
        try {
            int pos = pane.getCaretPosition();
            pane.getDocument().insertString(pos, "\n• " + p + "\n", null);
            pane.requestFocusInWindow();
        } catch (Exception ignored) {}
    }

    private JPanel buildRightSidebar() {
        JPanel side = new JPanel();
        side.setOpaque(false);
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setPreferredSize(new Dimension(360, 0));

        side.add(goalsCard());
        side.add(Box.createVerticalStrut(10));
        side.add(photosCard());
        side.add(Box.createVerticalStrut(10));
        side.add(scheduleCard());
        return side;
    }

    private JPanel goalsCard() {
        Ui.RoundedPanel card = sectionCard("GOALS FOR YOUR FUTURE SELF");
        JList<String> list = new JList<>(goalModel);
        list.setBackground(Theme.SURFACE_ALT);
        list.setForeground(Theme.TEXT);
        list.setFont(Theme.FONT_UI);

        JTextField input = new JTextField();
        Ui.styleField(input);
        Ui.ModernButton addBtn = new Ui.ModernButton("Add", Ui.BtnStyle.PRIMARY, 8, new Insets(6, 12, 6, 12));
        Ui.ModernButton rmBtn = new Ui.ModernButton("Remove Selected", Ui.BtnStyle.GHOST, 8, new Insets(5, 10, 5, 10));

        Runnable doAdd = () -> {
            String t = input.getText().trim();
            if (!t.isEmpty()) {
                goalModel.addElement(t);
                input.setText("");
            }
        };
        addBtn.addActionListener(e -> doAdd.run());
        input.addActionListener(e -> doAdd.run());
        rmBtn.addActionListener(e -> {
            int idx = list.getSelectedIndex();
            if (idx >= 0) goalModel.remove(idx);
        });

        JPanel inputRow = new JPanel(new BorderLayout(6, 0));
        inputRow.setOpaque(false);
        inputRow.add(input, BorderLayout.CENTER);
        inputRow.add(addBtn, BorderLayout.EAST);

        JScrollPane sp = Ui.scroll(list);
        sp.setPreferredSize(new Dimension(320, 110));

        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.setOpaque(false);
        body.add(inputRow, BorderLayout.NORTH);
        body.add(sp, BorderLayout.CENTER);
        body.add(rmBtn, BorderLayout.SOUTH);
        card.add(body, BorderLayout.CENTER);
        return card;
    }

    private JPanel photosCard() {
        Ui.RoundedPanel card = sectionCard("PHOTO ATTACHMENTS (MAX 5 MB)");
        JList<Attachment> list = new JList<>(photoModel);
        list.setBackground(Theme.SURFACE_ALT);
        list.setFixedCellHeight(46);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object val, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, val, i, s, f);
                Attachment a = (Attachment) val;
                setText(a.name + "  (" + Math.max(1, a.data.length / 1024) + " KB)");
                setBackground(s ? Theme.ACCENT_DARK : Theme.SURFACE_ALT);
                setForeground(Theme.TEXT);
                setBorder(Ui.paddedBorder(4, 8, 4, 8));
                ImageIcon icon = thumbCache.get(a);
                if (icon == null && a.data != null) {
                    try {
                        Image img = ImageIO.read(new ByteArrayInputStream(a.data));
                        if (img != null) {
                            icon = new ImageIcon(img.getScaledInstance(34, 34, Image.SCALE_SMOOTH));
                            thumbCache.put(a, icon);
                        }
                    } catch (Exception ignored) {}
                }
                setIcon(icon);
                return this;
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    new PhotoLightboxDialog(EditorDialog.this, list.getSelectedValue()).setVisible(true);
                }
            }
        });

        Ui.ModernButton addBtn = new Ui.ModernButton("Add Photo...", Ui.BtnStyle.SECONDARY, 8, new Insets(6, 12, 6, 12));
        Ui.ModernButton rmBtn = new Ui.ModernButton("Remove", Ui.BtnStyle.GHOST, 8, new Insets(6, 10, 6, 10));
        addBtn.addActionListener(e -> addPhoto());
        rmBtn.addActionListener(e -> {
            int idx = list.getSelectedIndex();
            if (idx >= 0) {
                photoModel.remove(idx);
                letter.attachments.remove(idx);
            }
        });

        JScrollPane sp = Ui.scroll(list);
        sp.setPreferredSize(new Dimension(320, 100));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        btns.setOpaque(false);
        btns.add(addBtn);
        btns.add(rmBtn);

        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.setOpaque(false);
        body.add(sp, BorderLayout.CENTER);
        body.add(btns, BorderLayout.SOUTH);
        card.add(body, BorderLayout.CENTER);
        return card;
    }

    private JPanel scheduleCard() {
        Ui.RoundedPanel card = sectionCard("DELIVERY & SEAL SCHEDULE");
        Ui.styleSpinner(deliverSp);
        Ui.styleSpinner(lockSp);

        JPanel fields = new JPanel(new GridLayout(0, 1, 0, 5));
        fields.setOpaque(false);
        JLabel l1 = new JLabel("Deliver email on:");
        l1.setForeground(Theme.MUTED);
        l1.setFont(Theme.FONT_SMALL);
        JLabel l2 = new JLabel("Lock & seal edits on:");
        l2.setForeground(Theme.MUTED);
        l2.setFont(Theme.FONT_SMALL);
        fields.add(l1);
        fields.add(deliverSp);
        fields.add(l2);
        fields.add(lockSp);

        JPanel presets = new JPanel(new GridLayout(2, 3, 5, 5));
        presets.setOpaque(false);
        presets.setBorder(Ui.paddedBorder(8, 0, 6, 0));
        presets.add(quickBtn("1m (Demo)", Calendar.MINUTE, 1));
        presets.add(quickBtn("1 Week", Calendar.DAY_OF_MONTH, 7));
        presets.add(quickBtn("1 Month", Calendar.MONTH, 1));
        presets.add(quickBtn("3 Months", Calendar.MONTH, 3));
        presets.add(quickBtn("1 Year", Calendar.YEAR, 1));
        presets.add(quickBtn("5 Years", Calendar.YEAR, 5));

        JLabel hint = new JLabel("<html>Until the lock date you can keep editing. After it, the letter is sealed until delivery.</html>");
        hint.setForeground(Theme.DIM);
        hint.setFont(Theme.FONT_SMALL);

        JPanel body = new JPanel(new BorderLayout(0, 4));
        body.setOpaque(false);
        body.add(fields, BorderLayout.NORTH);
        body.add(presets, BorderLayout.CENTER);
        body.add(hint, BorderLayout.SOUTH);
        card.add(body, BorderLayout.CENTER);
        return card;
    }

    private Ui.RoundedPanel sectionCard(String header) {
        Ui.RoundedPanel card = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        card.setLayout(new BorderLayout(0, 8));
        card.setBorder(Ui.paddedBorder(12, 14, 12, 14));
        JLabel h = new JLabel(header);
        h.setFont(new Font("SansSerif", Font.BOLD, 10));
        h.setForeground(Theme.ACCENT);
        card.add(h, BorderLayout.NORTH);
        return card;
    }

    private JButton quickBtn(String label, int field, int amount) {
        Ui.ModernButton b = new Ui.ModernButton(label, Ui.BtnStyle.SECONDARY, 8, new Insets(5, 6, 5, 6));
        b.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));
        b.addActionListener(e -> {
            Calendar c = Calendar.getInstance();
            c.add(field, amount);
            deliverSp.setValue(c.getTime());
            lockSp.setValue(new Date(Math.max(System.currentTimeMillis(), c.getTimeInMillis() - DAY)));
        });
        return b;
    }

    private static JSpinner dateSpinner(Date d) {
        JSpinner sp = new JSpinner(new SpinnerDateModel(d, null, null, Calendar.DAY_OF_MONTH));
        sp.setEditor(new JSpinner.DateEditor(sp, "yyyy-MM-dd HH:mm"));
        return sp;
    }

    private JPanel buildBottomBar() {
        Ui.RoundedPanel bar = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        bar.setLayout(new BorderLayout());
        bar.setBorder(Ui.paddedBorder(8, 14, 8, 14));

        JPanel leftInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 4));
        leftInfo.setOpaque(false);
        wordCountLabel.setForeground(Theme.MUTED);
        wordCountLabel.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));
        statusLabel.setForeground(Theme.DIM);
        statusLabel.setFont(Theme.FONT_SMALL);
        leftInfo.add(wordCountLabel);
        leftInfo.add(statusLabel);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        Ui.ModernButton saveB = new Ui.ModernButton("Save Draft", Ui.BtnStyle.SECONDARY);
        Ui.ModernButton schedB = new Ui.ModernButton(
                letter.state == LetterState.SCHEDULED ? "Update Schedule" : "Seal & Schedule", Ui.BtnStyle.PRIMARY);
        Ui.ModernButton closeB = new Ui.ModernButton("Close", Ui.BtnStyle.GHOST);

        saveB.addActionListener(e -> {
            if (!hasContent()) { warn("Write something first."); return; }
            persist();
            statusLabel.setText("Saved at " + now());
        });
        schedB.addActionListener(e -> schedule());
        closeB.addActionListener(e -> closeAndSave());

        btns.add(saveB);
        btns.add(schedB);
        btns.add(closeB);

        bar.add(leftInfo, BorderLayout.WEST);
        bar.add(btns, BorderLayout.EAST);
        return bar;
    }

    private void updateCounts() {
        try {
            String txt = pane.getDocument().getText(0, pane.getDocument().getLength()).trim();
            int chars = txt.length();
            int words = txt.isEmpty() ? 0 : txt.split("\\s+").length;
            int mins = Math.max(1, (int) Math.ceil(words / 200.0));
            wordCountLabel.setText(words + " words  •  " + chars + " chars" + (words > 0 ? "  •  ~" + mins + " min read" : ""));
        } catch (Exception ignored) {}
    }

    private void addPhoto() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Images (png, jpg, gif)", "png", "jpg", "jpeg", "gif"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            if (f.length() > MAX_PHOTO) { warn("That photo is larger than 5 MB."); return; }
            byte[] data = Files.readAllBytes(f.toPath());
            if (ImageIO.read(new ByteArrayInputStream(data)) == null) { warn("That file is not a readable image."); return; }
            Attachment att = new Attachment(f.getName(), data);
            letter.attachments.add(att);
            photoModel.addElement(att);
        } catch (Exception ex) {
            warn("Could not read the photo: " + ex.getMessage());
        }
    }

    private boolean hasContent() {
        try {
            return !titleField.getText().trim().isEmpty()
                    || !pane.getDocument().getText(0, pane.getDocument().getLength()).trim().isEmpty();
        } catch (Exception e) { return false; }
    }

    private boolean bodyEmpty() {
        try { return pane.getDocument().getText(0, pane.getDocument().getLength()).trim().isEmpty(); }
        catch (Exception e) { return true; }
    }

    private void persist() {
        letter.title = titleField.getText().trim();
        letter.html = pane.getText();
        letter.mood = (String) moodCombo.getSelectedItem();
        letter.goals.clear();
        for (int i = 0; i < goalModel.size(); i++) letter.goals.add(new Goal(goalModel.get(i)));
        if (letter.state == LetterState.DRAFT) letter.createdAt = System.currentTimeMillis();
        session.saveLetter(letter);
    }

    private void schedule() {
        long now = System.currentTimeMillis();
        long dt = ((Date) deliverSp.getValue()).getTime();
        long lk = ((Date) lockSp.getValue()).getTime();
        if (titleField.getText().trim().isEmpty()) { warn("Please give your letter a title."); return; }
        if (bodyEmpty()) { warn("Your letter is empty."); return; }
        if (dt <= now) { warn("The delivery date must be in the future."); return; }
        if (lk > dt) { warn("The lock date cannot be after the delivery date."); return; }
        if (!Mailer.isValid(session.account.email)) { warn("Set a valid email under Account first."); return; }

        long lockAt = Math.max(lk, now);
        String lockTxt = lockAt <= now ? "right now" : "on " + Fmt.dateTime(lockAt);
        if (JOptionPane.showConfirmDialog(this,
                "Your letter will be emailed to " + session.account.email + " on " + Fmt.dateTime(dt) + ".\n"
                        + "It becomes sealed (unreadable and uneditable) " + lockTxt + ".\n\nContinue?",
                "Seal Letter", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;

        persist();
        letter.deliverAt = dt;
        letter.lockAt = lockAt;
        letter.state = LetterState.SCHEDULED;
        letter.reminderSent = false;
        session.saveLetter(letter);
        autosave.stop();
        dispose();
    }

    private void closeAndSave() {
        autosave.stop();
        boolean registered = session.snapshot().contains(letter);
        if (hasContent() || registered) persist();
        dispose();
    }

    private void warn(String m) { JOptionPane.showMessageDialog(this, m, "Letter Editor", JOptionPane.WARNING_MESSAGE); }
    private static String now() { return new SimpleDateFormat("HH:mm:ss").format(new Date()); }
}

// ===== ReviewDialog & PhotoLightboxDialog =====

/** Delivered letter reflection studio with goal review, clickable photo gallery, and export. */
class ReviewDialog extends JDialog {
    ReviewDialog(Frame owner, Session session, Letter letter) {
        super(owner, "Review: " + letter, true);
        setSize(1180, 800);
        setMinimumSize(new Dimension(960, 680));
        setLocationRelativeTo(owner);
        getContentPane().setBackground(Theme.BG);

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(Ui.paddedBorder(16, 18, 14, 18));

        // Top Header Card
        Ui.RoundedPanel headCard = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        headCard.setLayout(new BorderLayout(12, 0));
        headCard.setBorder(Ui.paddedBorder(14, 18, 14, 18));

        JPanel hText = new JPanel(new GridLayout(2, 1, 0, 4));
        hText.setOpaque(false);
        JLabel titleLbl = new JLabel(letter.toString());
        titleLbl.setFont(new Font("Serif", Font.BOLD, 22));
        JLabel subLbl = new JLabel("Written " + Fmt.dateTime(letter.createdAt)
                + "   •   Delivered " + Fmt.dateTime(letter.deliveredAt)
                + "   •   Mood: " + letter.safeMood());
        subLbl.setForeground(Theme.MUTED);
        subLbl.setFont(Theme.FONT_SMALL);
        hText.add(titleLbl);
        hText.add(subLbl);

        Ui.ModernButton exportBtn = new Ui.ModernButton("Export Keepsake", Ui.BtnStyle.SECONDARY);
        exportBtn.addActionListener(e -> exportKeepsake(letter));
        headCard.add(hText, BorderLayout.CENTER);
        headCard.add(exportBtn, BorderLayout.EAST);

        // Center Split: Past Letter vs Today's Reply
        String safeHtml = (letter.html == null || letter.html.isEmpty())
                ? "<html><body style='font-family:serif;color:#777'><i>(Empty body)</i></body></html>" : letter.html;
        JEditorPane oldPane = new JEditorPane("text/html", safeHtml);
        oldPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        oldPane.setEditable(false);
        oldPane.setBackground(Theme.PAPER);
        oldPane.setForeground(Theme.PAPER_TEXT);
        oldPane.setBorder(Ui.paddedBorder(18, 22, 18, 22));
        oldPane.setCaretPosition(0);

        Ui.RoundedPanel leftCard = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        leftCard.setLayout(new BorderLayout(0, 8));
        leftCard.setBorder(Ui.paddedBorder(12, 12, 12, 12));
        JLabel pastH = new JLabel("YOUR PAST SELF WROTE");
        pastH.setFont(new Font("SansSerif", Font.BOLD, 10));
        pastH.setForeground(Theme.ACCENT);
        JScrollPane oldSp = Ui.scroll(oldPane);
        oldSp.setBorder(BorderFactory.createLineBorder(Theme.PAPER_BORDER));
        leftCard.add(pastH, BorderLayout.NORTH);
        leftCard.add(oldSp, BorderLayout.CENTER);

        JTextArea replyArea = new JTextArea(letter.reply == null ? "" : letter.reply);
        replyArea.setLineWrap(true);
        replyArea.setWrapStyleWord(true);
        replyArea.setFont(Theme.FONT_SERIF);
        replyArea.setBackground(Theme.PAPER);
        replyArea.setForeground(Theme.PAPER_TEXT);
        replyArea.setCaretColor(new Color(0x6D5324));
        replyArea.setBorder(Ui.paddedBorder(18, 22, 18, 22));

        Ui.RoundedPanel rightCard = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
        rightCard.setLayout(new BorderLayout(0, 8));
        rightCard.setBorder(Ui.paddedBorder(12, 12, 12, 12));
        String rHead = letter.repliedAt == 0 ? "YOUR REFLECTION TODAY"
                : "YOUR REFLECTION (SAVED " + Fmt.dateTime(letter.repliedAt).toUpperCase() + ")";
        JLabel repH = new JLabel(rHead);
        repH.setFont(new Font("SansSerif", Font.BOLD, 10));
        repH.setForeground(Theme.SUCCESS);
        JScrollPane repSp = Ui.scroll(replyArea);
        repSp.setBorder(BorderFactory.createLineBorder(Theme.PAPER_BORDER));
        rightCard.add(repH, BorderLayout.NORTH);
        rightCard.add(repSp, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCard, rightCard);
        split.setResizeWeight(0.5);
        split.setDividerSize(12);
        split.setOpaque(false);
        split.setBorder(BorderFactory.createEmptyBorder());

        // Bottom: Goals + Photos + Save/Close
        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));

        List<JComboBox<GoalStatus>> boxes = new ArrayList<>();
        if (!letter.goals.isEmpty()) {
            Ui.RoundedPanel goalWrap = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
            goalWrap.setLayout(new BorderLayout(0, 6));
            goalWrap.setBorder(Ui.paddedBorder(10, 14, 10, 14));
            JLabel gh = new JLabel("DID YOU REACH YOUR GOALS?");
            gh.setFont(new Font("SansSerif", Font.BOLD, 10));
            gh.setForeground(Theme.ACCENT);

            JPanel gp = new JPanel(new GridLayout(0, 2, 12, 6));
            gp.setOpaque(false);
            for (Goal g : letter.goals) {
                JLabel gl = new JLabel("•  " + g.text);
                gl.setFont(Theme.FONT_UI);
                JComboBox<GoalStatus> cb = new JComboBox<>(GoalStatus.values());
                Ui.styleCombo(cb);
                cb.setSelectedItem(g.status);
                boxes.add(cb);
                gp.add(gl);
                gp.add(cb);
            }
            JScrollPane gs = Ui.scroll(gp);
            gs.setBorder(BorderFactory.createEmptyBorder());
            gs.getViewport().setBackground(Theme.SURFACE);
            gs.setPreferredSize(new Dimension(100, Math.min(130, 16 + letter.goals.size() * 34)));
            goalWrap.add(gh, BorderLayout.NORTH);
            goalWrap.add(gs, BorderLayout.CENTER);
            bottom.add(goalWrap);
            bottom.add(Box.createVerticalStrut(8));
        }

        if (!letter.attachments.isEmpty()) {
            Ui.RoundedPanel photoWrap = new Ui.RoundedPanel(12, Theme.SURFACE, Theme.BORDER);
            photoWrap.setLayout(new BorderLayout(0, 6));
            photoWrap.setBorder(Ui.paddedBorder(10, 14, 10, 14));
            JLabel ph = new JLabel("ATTACHED PHOTOS (CLICK TO ENLARGE)");
            ph.setFont(new Font("SansSerif", Font.BOLD, 10));
            ph.setForeground(Theme.INFO);

            JPanel pp = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
            pp.setOpaque(false);
            for (Attachment a : letter.attachments) {
                try {
                    Image img = ImageIO.read(new ByteArrayInputStream(a.data));
                    if (img == null) continue;
                    int h = 92, w = Math.max(1, img.getWidth(null) * h / Math.max(1, img.getHeight(null)));
                    JLabel thumb = new JLabel(new ImageIcon(img.getScaledInstance(w, h, Image.SCALE_SMOOTH)));
                    thumb.setToolTipText(a.name + " (click to view)");
                    thumb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    thumb.setBorder(BorderFactory.createLineBorder(Theme.BORDER_STRONG));
                    thumb.addMouseListener(new MouseAdapter() {
                        @Override public void mouseClicked(MouseEvent e) {
                            new PhotoLightboxDialog(ReviewDialog.this, a).setVisible(true);
                        }
                    });
                    pp.add(thumb);
                } catch (Exception ignored) {}
            }
            JScrollPane ps = Ui.scroll(pp);
            ps.setBorder(BorderFactory.createEmptyBorder());
            ps.getViewport().setBackground(Theme.SURFACE);
            ps.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
            ps.setPreferredSize(new Dimension(100, 114));
            photoWrap.add(ph, BorderLayout.NORTH);
            photoWrap.add(ps, BorderLayout.CENTER);
            bottom.add(photoWrap);
            bottom.add(Box.createVerticalStrut(8));
        }

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        Ui.ModernButton saveBtn = new Ui.ModernButton("Save Reflection", Ui.BtnStyle.PRIMARY);
        Ui.ModernButton closeBtn = new Ui.ModernButton("Close", Ui.BtnStyle.GHOST);
        saveBtn.addActionListener(e -> {
            for (int i = 0; i < boxes.size(); i++) {
                letter.goals.get(i).status = (GoalStatus) boxes.get(i).getSelectedItem();
            }
            letter.reply = replyArea.getText().trim();
            if (!letter.reply.isEmpty()) letter.repliedAt = System.currentTimeMillis();
            session.save();
            dispose();
        });
        closeBtn.addActionListener(e -> dispose());
        btns.add(closeBtn);
        btns.add(saveBtn);
        bottom.add(btns);

        root.add(headCard, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private void exportKeepsake(Letter l) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(l.toString().replaceAll("[^A-Za-z0-9._-]", "_") + ".html"));
        fc.setFileFilter(new FileNameExtensionFilter("HTML Keepsake (*.html) or Text (*.txt)", "html", "txt"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            if (f.getName().toLowerCase().endsWith(".txt")) Session.exportText(l, f.toPath());
            else Session.exportHtml(l, f.toPath());
            JOptionPane.showMessageDialog(this, "Saved to " + f.getName(), "Exported", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
}

/** Modal full-size photo viewer. */
class PhotoLightboxDialog extends JDialog {
    PhotoLightboxDialog(JDialog owner, Attachment a) {
        super(owner, a.name, true);
        setSize(820, 620);
        setLocationRelativeTo(owner);
        getContentPane().setBackground(Theme.BG);
        setLayout(new BorderLayout(0, 10));

        JLabel imgLabel = new JLabel("", SwingConstants.CENTER);
        try {
            Image img = ImageIO.read(new ByteArrayInputStream(a.data));
            if (img != null) {
                int iw = img.getWidth(null), ih = img.getHeight(null);
                double scale = Math.min(760.0 / Math.max(1, iw), 510.0 / Math.max(1, ih));
                if (scale < 1.0) {
                    img = img.getScaledInstance((int) (iw * scale), (int) (ih * scale), Image.SCALE_SMOOTH);
                }
                imgLabel.setIcon(new ImageIcon(img));
            }
        } catch (Exception ignored) {
            imgLabel.setText("Could not render image.");
        }
        add(Ui.scroll(imgLabel), BorderLayout.CENTER);
        Ui.ModernButton close = new Ui.ModernButton("Close", Ui.BtnStyle.SECONDARY);
        close.addActionListener(e -> dispose());
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        foot.setBackground(Theme.BG);
        foot.add(close);
        add(foot, BorderLayout.SOUTH);
    }
}

// ===== OutboxDialog, SmtpDialog, AccountDialog =====

/** Searchable outbox viewer with browser open and cleanup actions. */
class OutboxDialog extends JDialog {
    private final DefaultListModel<Path> model = new DefaultListModel<>();
    private final List<Path> allFiles = new ArrayList<>();
    private final JList<Path> list = new JList<>(model);
    private final JEditorPane view = new JEditorPane("text/html", "<html><body style='font-family:sans-serif;color:#555'><i>Select an email to preview.</i></body></html>");

    OutboxDialog(Frame owner) {
        super(owner, "Email Outbox", true);
        setSize(1080, 700);
        setMinimumSize(new Dimension(860, 560));
        setLocationRelativeTo(owner);
        getContentPane().setBackground(Theme.BG);

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(Ui.paddedBorder(14, 16, 14, 16));

        JTextField filterField = new JTextField();
        Ui.styleField(filterField);
        filterField.setPreferredSize(new Dimension(280, 36));
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { applyFilter(filterField.getText()); }
            @Override public void removeUpdate(DocumentEvent e) { applyFilter(filterField.getText()); }
            @Override public void changedUpdate(DocumentEvent e) { applyFilter(filterField.getText()); }
        });

        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        JLabel hdr = new JLabel("Saved Outbox Messages");
        hdr.setFont(new Font("SansSerif", Font.BOLD, 16));
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        JLabel fLbl = new JLabel("Filter:");
        fLbl.setForeground(Theme.MUTED);
        fLbl.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));
        Ui.ModernButton openBrowser = new Ui.ModernButton("Open in Browser", Ui.BtnStyle.SECONDARY);
        Ui.ModernButton delBtn = new Ui.ModernButton("Delete", Ui.BtnStyle.DANGER);
        openBrowser.addActionListener(e -> openSelectedInBrowser());
        delBtn.addActionListener(e -> deleteSelected());
        right.add(fLbl);
        right.add(filterField);
        right.add(openBrowser);
        right.add(delBtn);
        top.add(hdr, BorderLayout.WEST);
        top.add(right, BorderLayout.EAST);

        list.setBackground(Theme.SURFACE);
        list.setForeground(Theme.TEXT);
        list.setFixedCellHeight(40);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                setText(((Path) v).getFileName().toString().replace(".html", ""));
                setBackground(s ? Theme.ACCENT_DARK : Theme.SURFACE);
                setForeground(Theme.TEXT);
                setBorder(Ui.paddedBorder(6, 10, 6, 10));
                return this;
            }
        });

        view.setEditable(false);
        view.setBackground(Color.WHITE);
        list.addListSelectionListener(e -> {
            Path p = list.getSelectedValue();
            if (p == null) return;
            try {
                view.setText(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
                view.setCaretPosition(0);
            } catch (IOException ex) {
                view.setText("<html><body>Could not read file.</body></html>");
            }
        });

        JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, Ui.scroll(list), Ui.scroll(view));
        sp.setDividerLocation(340);
        sp.setDividerSize(10);
        sp.setOpaque(false);

        JLabel note = new JLabel("Local folder: " + Mailer.OUTBOX);
        note.setForeground(Theme.DIM);
        note.setFont(Theme.FONT_SMALL);

        root.add(top, BorderLayout.NORTH);
        root.add(sp, BorderLayout.CENTER);
        root.add(note, BorderLayout.SOUTH);
        setContentPane(root);

        loadFiles();
    }

    private void loadFiles() {
        allFiles.clear();
        try (Stream<Path> s = Files.exists(Mailer.OUTBOX) ? Files.list(Mailer.OUTBOX) : Stream.<Path>empty()) {
            List<Path> files = s.sorted().collect(Collectors.toList());
            for (int i = files.size() - 1; i >= 0; i--) allFiles.add(files.get(i));
        } catch (IOException ignored) {}
        applyFilter("");
    }

    private void applyFilter(String q) {
        String s = q.trim().toLowerCase();
        model.clear();
        for (Path p : allFiles) {
            if (s.isEmpty() || p.getFileName().toString().toLowerCase().contains(s)) model.addElement(p);
        }
    }

    private void openSelectedInBrowser() {
        Path p = list.getSelectedValue();
        if (p == null) return;
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(p.toUri());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not launch browser: " + ex.getMessage());
        }
    }

    private void deleteSelected() {
        Path p = list.getSelectedValue();
        if (p == null) return;
        try {
            Files.deleteIfExists(p);
            loadFiles();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not delete file: " + ex.getMessage());
        }
    }
}

/** In-app SMTP Settings & Connection Tester dialog. */
class SmtpDialog extends JDialog {
    private final JTextField hostF = new JTextField(22);
    private final JTextField portF = new JTextField(22);
    private final JTextField userF = new JTextField(22);
    private final JPasswordField passF = new JPasswordField(22);
    private final JTextField fromF = new JTextField(22);
    private final JLabel statusLbl = new JLabel(" ");

    SmtpDialog(Frame owner, String defaultRecipient) {
        super(owner, "SMTP Email Settings", true);
        setSize(480, 470);
        setLocationRelativeTo(owner);
        getContentPane().setBackground(Theme.BG);

        Properties existing = Mailer.loadSmtpConfig();
        hostF.setText(existing.getProperty("host", "smtp.gmail.com"));
        portF.setText(existing.getProperty("port", "465"));
        userF.setText(existing.getProperty("user", ""));
        passF.setText(existing.getProperty("password", ""));
        fromF.setText(existing.getProperty("from", ""));

        Ui.RoundedPanel card = new Ui.RoundedPanel(14, Theme.SURFACE, Theme.BORDER);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(Ui.paddedBorder(20, 22, 20, 22));

        JLabel info = new JLabel("<html>Configure SSL SMTP (port 465) to deliver letters to your inbox in addition to the local outbox.</html>");
        info.setForeground(Theme.MUTED);
        info.setFont(Theme.FONT_SMALL);
        info.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(info);
        card.add(Box.createVerticalStrut(12));

        addField(card, "SMTP Host", hostF);
        addField(card, "SSL Port", portF);
        addField(card, "Username", userF);
        addField(card, "App Password", passF);
        addField(card, "From Address (optional)", fromF);

        statusLbl.setFont(Theme.FONT_SMALL);
        statusLbl.setForeground(Theme.MUTED);
        statusLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(statusLbl);
        card.add(Box.createVerticalStrut(10));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        btns.setAlignmentX(Component.LEFT_ALIGNMENT);
        Ui.ModernButton clearBtn = new Ui.ModernButton("Disable SMTP", Ui.BtnStyle.DANGER);
        Ui.ModernButton testBtn = new Ui.ModernButton("Send Test", Ui.BtnStyle.SECONDARY);
        Ui.ModernButton saveBtn = new Ui.ModernButton("Save", Ui.BtnStyle.PRIMARY);

        clearBtn.addActionListener(e -> {
            try {
                Mailer.clearSmtpConfig();
                statusLbl.setForeground(Theme.WARNING);
                statusLbl.setText("SMTP disabled. App will use local outbox only.");
            } catch (IOException ex) {
                statusLbl.setForeground(Theme.DANGER);
                statusLbl.setText(ex.getMessage());
            }
        });
        testBtn.addActionListener(e -> testConnection(defaultRecipient));
        saveBtn.addActionListener(e -> saveConfig());

        btns.add(clearBtn);
        btns.add(testBtn);
        btns.add(saveBtn);
        card.add(btns);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.setBorder(Ui.paddedBorder(14, 14, 14, 14));
        root.add(card, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void addField(JPanel parent, String label, JTextField field) {
        JLabel l = new JLabel(label);
        l.setForeground(Theme.MUTED);
        l.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        Ui.styleField(field);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        parent.add(l);
        parent.add(Box.createVerticalStrut(4));
        parent.add(field);
        parent.add(Box.createVerticalStrut(10));
    }

    private Properties collectProps() {
        Properties p = new Properties();
        p.setProperty("host", hostF.getText().trim());
        p.setProperty("port", portF.getText().trim());
        p.setProperty("user", userF.getText().trim());
        p.setProperty("password", new String(passF.getPassword()));
        p.setProperty("from", fromF.getText().trim().isEmpty() ? userF.getText().trim() : fromF.getText().trim());
        return p;
    }

    private void saveConfig() {
        try {
            Mailer.saveSmtpConfig(collectProps());
            dispose();
        } catch (IOException ex) {
            statusLbl.setForeground(Theme.DANGER);
            statusLbl.setText("Could not save: " + ex.getMessage());
        }
    }

    private void testConnection(String recipient) {
        Properties p = collectProps();
        statusLbl.setForeground(Theme.ACCENT);
        statusLbl.setText("Sending test email to " + recipient + "...");
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception {
                Mailer.testSmtp(p, recipient);
                return null;
            }
            @Override protected void done() {
                try {
                    get();
                    statusLbl.setForeground(Theme.SUCCESS);
                    statusLbl.setText("Test email sent successfully to " + recipient + "!");
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    statusLbl.setForeground(Theme.DANGER);
                    statusLbl.setText("Failed: " + t.getMessage());
                }
            }
        }.execute();
    }
}

/** Account settings & password rotation dialog (re-encrypts vault with new PBKDF2 key). */
class AccountDialog extends JDialog {
    AccountDialog(Frame owner, Session session) {
        super(owner, "Account & Vault Security", true);
        setSize(470, 490);
        setLocationRelativeTo(owner);
        getContentPane().setBackground(Theme.BG);

        Ui.RoundedPanel card = new Ui.RoundedPanel(14, Theme.SURFACE, Theme.BORDER);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(Ui.paddedBorder(20, 22, 20, 22));

        JLabel userInfo = new JLabel("Signed in as " + session.account.username
                + (session.account.createdAt > 0 ? "  •  Joined " + Fmt.date(session.account.createdAt) : ""));
        userInfo.setForeground(Theme.ACCENT);
        userInfo.setFont(Theme.FONT_BOLD);
        userInfo.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(userInfo);
        card.add(Box.createVerticalStrut(14));

        JTextField emailF = new JTextField(session.account.email);
        JTextField backupF = new JTextField(session.account.backupEmail);
        JPasswordField curPw = new JPasswordField();
        JPasswordField newPw = new JPasswordField();

        addField(card, "Primary Delivery Email", emailF);
        addField(card, "Backup Email (optional)", backupF);

        JLabel secSep = new JLabel("CHANGE VAULT PASSWORD (OPTIONAL)");
        secSep.setFont(new Font("SansSerif", Font.BOLD, 10));
        secSep.setForeground(Theme.DIM);
        secSep.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(Box.createVerticalStrut(6));
        card.add(secSep);
        card.add(Box.createVerticalStrut(8));

        addField(card, "Current Password", curPw);
        addField(card, "New Password (min 6 chars)", newPw);

        JLabel msg = new JLabel(" ");
        msg.setFont(Theme.FONT_SMALL);
        msg.setForeground(Theme.DANGER);
        msg.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(msg);
        card.add(Box.createVerticalStrut(10));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        btns.setAlignmentX(Component.LEFT_ALIGNMENT);
        Ui.ModernButton cancelB = new Ui.ModernButton("Cancel", Ui.BtnStyle.GHOST);
        Ui.ModernButton saveB = new Ui.ModernButton("Save Changes", Ui.BtnStyle.PRIMARY);
        cancelB.addActionListener(e -> dispose());
        saveB.addActionListener(e -> {
            String em = emailF.getText().trim(), bk = backupF.getText().trim();
            if (!Mailer.isValid(em) || (!bk.isEmpty() && !Mailer.isValid(bk))) {
                msg.setText("Please enter valid email addresses.");
                return;
            }
            char[] cp = curPw.getPassword();
            char[] np = newPw.getPassword();
            try {
                if (cp.length > 0 || np.length > 0) {
                    session.changePassword(cp, np);
                }
                session.account.email = em;
                session.account.backupEmail = bk;
                session.save();
                dispose();
            } catch (Exception ex) {
                msg.setText(ex.getMessage());
            } finally {
                Arrays.fill(cp, '\0');
                Arrays.fill(np, '\0');
            }
        });
        btns.add(cancelB);
        btns.add(saveB);
        card.add(btns);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.setBorder(Ui.paddedBorder(14, 14, 14, 14));
        root.add(card, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void addField(JPanel parent, String label, JTextField field) {
        JLabel l = new JLabel(label);
        l.setForeground(Theme.MUTED);
        l.setFont(Theme.FONT_SMALL.deriveFont(Font.BOLD));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        Ui.styleField(field);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        parent.add(l);
        parent.add(Box.createVerticalStrut(4));
        parent.add(field);
        parent.add(Box.createVerticalStrut(10));
    }
};

