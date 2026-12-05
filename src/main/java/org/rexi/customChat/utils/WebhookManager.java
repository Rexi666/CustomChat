package org.rexi.customChat.utils;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.rexi.customChat.CustomChat;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class WebhookManager {

    private final CustomChat plugin;

    public WebhookManager(CustomChat plugin) {
        this.plugin = plugin;
    }

    /**
     * Este método debe llamarse desde el hilo principal.
     * La petición HTTP se ejecuta internamente de forma asíncrona.
     */
    public void send(Player player, String content) {
        if (player == null) {
            return;
        }

        String webhookUrl = plugin.getConfig().getString(
                "discord_hook.url",
                ""
        );

        if (webhookUrl == null || webhookUrl.isBlank()) {
            plugin.getLogger().warning(
                    "The Discord webhook URL is empty."
            );
            return;
        }

        String playerName = player.getName();
        String playerUuid = player.getUniqueId().toString();

        /*
         * Primero se procesan los placeholders de la configuración.
         * {message} se sustituye después para que PlaceholderAPI no
         * procese placeholders escritos por el jugador.
         */
        String username = processTemplate(
                player,
                plugin.getConfig().getString(
                        "discord_hook.username",
                        "{player}"
                ),
                playerName
        );

        String title = processTemplate(
                player,
                plugin.getConfig().getString(
                        "discord_hook.embed.title",
                        "New Message from **{player}**"
                ),
                playerName
        );

        String messageTemplate = processTemplate(
                player,
                plugin.getConfig().getString(
                        "discord_hook.message",
                        "**{player}**: {message}"
                ),
                playerName
        );

        String message = messageTemplate.replace("{message}", content);

        String finalUsername = stripMinecraftFormatting(username);
        String finalTitle = stripMinecraftFormatting(title);
        String finalMessage = stripMinecraftFormatting(message);

        boolean embedEnabled = plugin.getConfig().getBoolean(
                "discord_hook.embed.enabled",
                true
        );

        int color = parseColor(
                plugin.getConfig().getString(
                        "discord_hook.embed.color_rgb",
                        "8,139,168"
                )
        );

        String avatarUrl =
                "https://minotar.net/helm/" + playerUuid + "/64.png";

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () ->
                sendRequest(
                        webhookUrl,
                        finalUsername,
                        avatarUrl,
                        finalTitle,
                        finalMessage,
                        embedEnabled,
                        color
                )
        );
    }

    /**
     * Sustituye {player} y después procesa PlaceholderAPI.
     */
    private String processTemplate(
            Player player,
            String template,
            String playerName
    ) {
        if (template == null) {
            return "";
        }

        String result = template.replace("{player}", playerName);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            result = PlaceholderAPI.setPlaceholders(player, result);
        }

        return result;
    }

    private void sendRequest(
            String webhookUrl,
            String username,
            String avatarUrl,
            String title,
            String message,
            boolean embedEnabled,
            int color
    ) {
        HttpURLConnection connection = null;

        try {
            URL url = new URL(webhookUrl);
            connection = (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("POST");
            connection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=UTF-8"
            );
            connection.setRequestProperty(
                    "User-Agent",
                    "CustomChat-DiscordWebhook"
            );

            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setDoOutput(true);

            String payload;

            if (embedEnabled) {
                payload = """
                        {
                          "username": "%s",
                          "avatar_url": "%s",
                          "embeds": [
                            {
                              "title": "%s",
                              "description": "%s",
                              "color": %d
                            }
                          ]
                        }
                        """.formatted(
                        escape(username),
                        escape(avatarUrl),
                        escape(title),
                        escape(message),
                        color
                );
            } else {
                payload = """
                        {
                          "username": "%s",
                          "avatar_url": "%s",
                          "content": "%s"
                        }
                        """.formatted(
                        escape(username),
                        escape(avatarUrl),
                        escape(message)
                );
            }

            try (OutputStream outputStream = connection.getOutputStream()) {
                outputStream.write(
                        payload.getBytes(StandardCharsets.UTF_8)
                );
            }

            int responseCode = connection.getResponseCode();

            if (responseCode < 200 || responseCode >= 300) {
                plugin.getLogger().warning(
                        "Discord webhook returned HTTP status "
                                + responseCode
                );
            }
        } catch (Exception exception) {
            plugin.getLogger().severe(
                    "Could not send Discord webhook: "
                            + exception.getMessage()
            );
            exception.printStackTrace();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private String escape(String text) {
        return text == null ? "" : text
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "")
                .replace("\t", "\\t");
    }

    private int parseColor(String configuredColor) {
        int red = 8;
        int green = 139;
        int blue = 168;

        if (configuredColor != null) {
            try {
                String[] parts = configuredColor.split(",");

                if (parts.length == 3) {
                    red = clampColor(
                            Integer.parseInt(parts[0].trim())
                    );
                    green = clampColor(
                            Integer.parseInt(parts[1].trim())
                    );
                    blue = clampColor(
                            Integer.parseInt(parts[2].trim())
                    );
                } else {
                    plugin.getLogger().warning(
                            "Invalid discord_hook.embed.color_rgb: "
                                    + configuredColor
                                    + ". Expected format: 8,139,168"
                    );
                }
            } catch (NumberFormatException exception) {
                plugin.getLogger().warning(
                        "Invalid discord_hook.embed.color_rgb: "
                                + configuredColor
                );
            }
        }

        return (red << 16) + (green << 8) + blue;
    }

    private int clampColor(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private String stripMinecraftFormatting(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        return text
                // Colores hexadecimales: &#1a66ff
                .replaceAll("(?i)&#[0-9a-f]{6}", "")

                // Formato hexadecimal antiguo: &x&1&a&6&6&f&f
                .replaceAll("(?i)&x(?:&[0-9a-f]){6}", "")

                // Colores y formatos con &: &a, &l, &r...
                .replaceAll("(?i)&[0-9a-fk-or]", "")

                // Colores y formatos con §
                .replaceAll("(?i)§x(?:§[0-9a-f]){6}", "")
                .replaceAll("(?i)§[0-9a-fk-or]", "")

                // Etiquetas MiniMessage
                .replaceAll("<[^>]+>", "");
    }
}