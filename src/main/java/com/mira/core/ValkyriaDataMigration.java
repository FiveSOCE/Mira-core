package com.mira.core;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
                }
            }
            plugin.getLogger().info("Legacy MiraCore data migration checked. Original plugins/MiraCore data is retained as a backup.");
        } catch (IOException e) {
            throw new IllegalStateException("Cannot safely migrate MiraCore data into ValkyriaCore. Plugin startup aborted to prevent data loss.", e);
        }
    }
}
