package com.starvanguard;

import java.awt.Dimension;
import java.awt.Image;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/**
 * Entry point for Star Vanguard (Java + LLM Arcade Space Shooter).
 */
public final class Main {

    private Main() {}

    private static final class GamePanel extends JPanel {
        private static final long serialVersionUID = 1L;

        private GamePanel() {
            setPreferredSize(new Dimension(800, 600));
            setDoubleBuffered(true);
        }
    }

    public static void main(String[] args) {
        Properties config = loadConfig();
        String title = config.getProperty("window.title", "Star Vanguard — Java + LLM Arcade");

        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame(title);
            frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
            frame.setResizable(false);

            Image icon = loadIcon();
            if (icon != null) {
                frame.setIconImage(icon);
            }

            GamePanel panel = new GamePanel();
            frame.setContentPane(panel);
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            panel.requestFocusInWindow();
        });
    }

    private static Properties loadConfig() {
        Properties props = new Properties();
        try (InputStream in = Main.class.getResourceAsStream("/config.properties")) {
            if (in != null) {
                props.load(in);
                return props;
            }
        } catch (Exception ignored) {
            // Fall through to disk path
        }
        Path diskPath = Path.of("resources", "config.properties");
        if (Files.exists(diskPath)) {
            try (InputStream in = Files.newInputStream(diskPath)) {
                props.load(in);
            } catch (Exception ignored) {
                // Use defaults
            }
        }
        return props;
    }

    private static Image loadIcon() {
        try (InputStream in = Main.class.getResourceAsStream("/icon.png")) {
            if (in != null) return ImageIO.read(in);
        } catch (Exception ignored) {
            // Fall through to disk path
        }
        Path diskPath = Path.of("resources", "icon.png");
        if (Files.exists(diskPath)) {
            try {
                return ImageIO.read(diskPath.toFile());
            } catch (Exception ignored) {
                // Ignore missing/unreadable icon
            }
        }
        return null;
    }
}
