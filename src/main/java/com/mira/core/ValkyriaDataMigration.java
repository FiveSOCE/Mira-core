package com.mira.core;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

/**
 * One-way, non-destructive copy of pre-rebrand plugin data.
 * Existing ValkyriaCore files always win. Legacy MiraCore files are never deleted.
 */
final class ValkyriaDataMigration {
    private ValkyriaDataMigration() { }

    static void migrate(JavaPlugin plugin) {
        Path destination = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        Path pluginDirectory = destination.getParent();
        if (pluginDirectory == null) return;
        Path previous = pluginDirectory.resolve("MiraCore");
        if (!Files.isDirectory(previous)) return;
        try (Stream<Path> files = Files.walk(previous)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path relative = previous.relativize(source);
                Path target = destination.resolve(relative).normalize();
                if (!target.startsWith(destination)) throw new IOException("Unsafe legacy data path: " + relative);
                Files.createDirectories(target.getParent());
                if (!Files.exists(target)) {
                    Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
                    if (relative.toString().equals("config.yml")) rebrandImportedConfig(target);
                    if (relative.getFileName().toString().startsWith("essentials-messages_")
                            && relative.getFileName().toString().endsWith(".properties")) {
                        rebrandImportedEssentialsMessages(target);
                    }
                }
            }
            plugin.getLogger().info("Legacy MiraCore data migration checked. Original plugins/MiraCore data is retained as a backup.");
        } catch (IOException e) {
            throw new IllegalStateException("Cannot safely migrate MiraCore data into ValkyriaCore. Plugin startup aborted to prevent data loss.", e);
        }
    }

    private static void rebrandImportedEssentialsMessages(Path target) throws IOException {
        String old = Files.readString(target, StandardCharsets.UTF_8);
        String updated = old.replace("<bold>Mira</bold>", "<bold>Valkyria</bold>");
        if (!updated.equals(old)) Files.writeString(target, updated, StandardCharsets.UTF_8);
    }

    /** Replace only presentation in an imported old default. Leave all other modules' IDs intact. */
    private static void rebrandImportedConfig(Path target) throws IOException {
        String old = Files.readString(target, StandardCharsets.UTF_8);
        String separator = "# Report-only GitHub release checks.";
        String remainder = "# First-join starter workflow.";
        int start = old.indexOf(separator);
        int end = old.indexOf(remainder);
        String migrated;
        if (start >= 0 && end > start) {
            migrated = old.substring(0, start).replace("Mira", "Valkyria")
                    + old.substring(start, end)
                        .replace("MiraCore: ", "ValkyriaCore: ")
                        .replace("FiveSOCE/MIra-core", "FiveSOCE/Valkyria-Core")
                    + old.substring(end).replace("Mira", "Valkyria").replace("Valkyriakits.starter", "Mirakits.starter");
        } else {
            // Unexpected user configuration structure: do not rewrite it.
            return;
        }
        Files.writeString(target, migrated, StandardCharsets.UTF_8);
    }
}
