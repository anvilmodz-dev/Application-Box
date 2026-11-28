package genesys.memory;

import spawner.main_frame;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.*;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class local_storage {

	public static void initialize_environment_directories() {

		// Use Path API for safer cross-platform path building
		Path homePath = Paths.get(local_storage.get_default_path());
		Path baseWorkPath = homePath.resolve("ApkBox_Environment");

		System.out.println("Program workspace : " + baseWorkPath.toAbsolutePath());

		File env_dir = baseWorkPath.toFile();

		if (!env_dir.exists()) {
			env_dir.mkdirs();

			// Create subdirectories using resolve to ensure correct slashes
			Path decompiled = baseWorkPath.resolve("Decompiled");
			Path compiled   = baseWorkPath.resolve("Compiled");
			Path extracted  = baseWorkPath.resolve("Extracted");
			Path resources  = baseWorkPath.resolve("Resources");
			Path logs       = baseWorkPath.resolve("Logs");

			decompiled.toFile().mkdirs();
			compiled.toFile().mkdirs();
			extracted.toFile().mkdirs();
			resources.toFile().mkdirs();
			logs.toFile().mkdirs();

			// save all to cache
			cacheManager.write_to_cache("env_base_path",       baseWorkPath.toAbsolutePath().toString());
			cacheManager.write_to_cache("env_decompiled_path", decompiled.toAbsolutePath().toString());
			cacheManager.write_to_cache("env_compiled_path",   compiled.toAbsolutePath().toString());
			cacheManager.write_to_cache("env_extracted_path",  extracted.toAbsolutePath().toString());
			cacheManager.write_to_cache("env_resources_path",  resources.toAbsolutePath().toString());
			cacheManager.write_to_cache("env_logs_path",       logs.toAbsolutePath().toString());
		}

		// Always keep the resource category folders present (new installs and
		// upgrades both get the same tidy layout).
		Path resourceRoot = baseWorkPath.resolve("Resources");
		resourceRoot.toFile().mkdirs();
		String[] resourceGroups = {
				"reverse_engineering", "reverse_engineering/keystore",
				"reverse_engineering/crypto",
				"networking", "networking/adb", "networking/scrcpy",
				"networking/pentest",
				"media_tools", "media_tools/ffmpeg",
				"downloaders", "compression", "ui", "ui/logos"
		};
		for (String group : resourceGroups) {
			resourceRoot.resolve(group).toFile().mkdirs();
		}
	}

    ///

	public static void enable_drag_drop_file(JTextComponent field, boolean apkOnly) {
		new DropTarget(field, new DropTargetListener() {

			@Override
			public void drop(DropTargetDropEvent dtde) {

				try {

					dtde.acceptDrop(DnDConstants.ACTION_COPY);
					java.util.List<File> dropped = (java.util.List<File>) dtde.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);

					if (dropped.isEmpty()) return;

					File f = dropped.get(0);
					if (apkOnly && !f.getName().toLowerCase().endsWith(".apk")) {
						appendToLog("Only APK files allowed here\n","info");
						return;
					}

					field.setText(f.getAbsolutePath());

				} catch (Exception ex) {
					ex.printStackTrace();
				}
			}

			@Override public void dragEnter(DropTargetDragEvent dtde) {}
			@Override public void dragOver(DropTargetDragEvent dtde) {}
			@Override public void dropActionChanged(DropTargetDragEvent dtde) {}
			@Override public void dragExit(DropTargetEvent dte) {}
		});
	}

	public static String get_default_path(){
        File jarLocation = null;

        try {
            jarLocation = new File(main_frame.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }

        return jarLocation.getParentFile().getAbsolutePath() + File.separator;
	}

	public static File selectDirectory(String title) {
		return selectDirectory(null, title);
	}

	public static File selectDirectory(Component parent, String title) {
		JFileChooser fileChooser = new JFileChooser();
		fileChooser.setDialogTitle(title);
		fileChooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
		fileChooser.setAcceptAllFileFilterUsed(true);

		File defaultDir = new File(get_default_path());
		if (defaultDir.exists()) {
			fileChooser.setCurrentDirectory(defaultDir);
		}

		int userSelection = fileChooser.showOpenDialog(parent);
		if (userSelection == JFileChooser.APPROVE_OPTION) {
			return fileChooser.getSelectedFile();
		}
		return null;
	}

	/**
	 * Best starting folder for a chooser opened from a path field: the
	 * field's own folder when the path is a file, the path itself when it is
	 * a directory, its nearest existing parent otherwise. Never returns null.
	 */
	public static File startDirFor(String currentPath) {
		try {
			if (currentPath != null && !currentPath.trim().isEmpty()) {
				File f = new File(currentPath.trim());
				if (f.isDirectory()) return f;
				File parent = f.getParentFile();
				while (parent != null && !parent.isDirectory()) parent = parent.getParentFile();
				if (parent != null && parent.isDirectory()) return parent;
			}
		} catch (Exception ignored) {}
		File fallback = new File(get_default_path());
		return fallback.isDirectory() ? fallback : new File(System.getProperty("user.home", "."));
	}

	/** Points an existing chooser at the last path the user used. */
	public static void applyStartDir(JFileChooser chooser, String currentPath) {
		if (chooser == null) return;
		try {
			File dir = startDirFor(currentPath);
			if (dir != null) chooser.setCurrentDirectory(dir);
			if (currentPath != null && !currentPath.trim().isEmpty()) {
				File f = new File(currentPath.trim());
				if (f.isFile()) chooser.setSelectedFile(f);
			}
		} catch (Exception ignored) {}
	}

	/** Fresh chooser already pointing at the last used path. */
	public static JFileChooser chooser(String currentPath, int selectionMode, String title) {
		JFileChooser fc = new JFileChooser();
		fc.setDialogTitle(title);
		fc.setFileSelectionMode(selectionMode);
		fc.setAcceptAllFileFilterUsed(true);
		applyStartDir(fc, currentPath);
		return fc;
	}

	private static void cleanupDirectory(Path folderPath) {
		// This is already cross-platform as it uses Java Streams and File::delete
		try (java.util.stream.Stream<Path> walk = Files.walk(folderPath)) {
			walk.sorted(java.util.Comparator.reverseOrder())
					.map(Path::toFile)
					.forEach(File::delete);
			appendToLog("Cleaned up temporary build directory.", "debug");
		} catch (IOException e) {
			appendToLog("Note: Could not delete build folder (may be in use).", "debug");
		}
	}

	public static String read(String path) throws IOException {
		Path filePath = Paths.get(path);
		if (!Files.exists(filePath)) {
			Files.createFile(filePath);
		}
		return Files.readString(filePath, StandardCharsets.UTF_8);
	}

	public static void write(String path, String content) {
		try {
			Path filePath = Paths.get(path);
			String contentWithNewLine = content + System.lineSeparator();

			if (!Files.exists(filePath)) {
				Files.createFile(filePath);
			}
			Files.write(filePath, contentWithNewLine.getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	/**
	 * CROSS-PLATFORM REPLACEMENT for CMD-based deletion
	 */
	public static boolean delete_path(String pathStr) {
		Path path = Paths.get(pathStr);
		if (!Files.exists(path)) return true;

		try {
			if (Files.isDirectory(path)) {
				deleteDirectoryContents(path);
				Files.delete(path); // Delete the root folder after contents are gone
			} else {
				Files.deleteIfExists(path);
			}
			return !Files.exists(path);
		} catch (IOException e) {
			appendToLog("Delete failed: " + e.getMessage(), "error");
			return false;
		}
	}

	public static void delete(String file_path) {
		try {
			Files.deleteIfExists(Paths.get(file_path));
		} catch (IOException ex) {
			System.err.println("delete failed: " + ex.getMessage());
		}
	}

	/**
	 * CROSS-PLATFORM USERNAME
	 */
	public static String getUsername() {
		// System property is reliable across Windows, Linux, and Mac
		String user = System.getProperty("user.name");
		if (user == null || user.isEmpty()) {
			user = System.getenv("USER"); // Standard Linux/Mac env var
		}
		return user;
	}

	public static boolean renameApk(String fullPath, String newName) {
		appendToLog("Renaming apk : " + fullPath, "debug");
		try {
			Path path = Paths.get(fullPath);
			boolean wasDirectory = false;

			if (Files.isDirectory(path)) {
				wasDirectory = true;
				try (java.util.stream.Stream<Path> walk = Files.walk(path)) {
					path = walk.filter(p -> !Files.isDirectory(p))
							.filter(p -> p.toString().toLowerCase().endsWith(".apk"))
							.findFirst()
							.orElse(null);
				}
				if (path == null) return false;
			}

			String sanitizedName = newName.toLowerCase().endsWith(".apk") ? newName : newName + ".apk";
			Path destinationFolder = wasDirectory ? Paths.get(fullPath).getParent() : path.getParent();
			Path targetPath = destinationFolder.resolve(sanitizedName);

			Files.move(path, targetPath, StandardCopyOption.REPLACE_EXISTING);

			if (Files.exists(targetPath)) {
				if (wasDirectory) cleanupDirectory(Paths.get(fullPath));
				return true;
			}
		} catch (IOException e) {
			appendToLog("Rename Error: " + e.getMessage(), "error");
		}
		return false;
	}

	public static boolean changeApkName(File root, String newName) {
		if (root == null || !root.exists()) return false;
		try {
			try (java.util.stream.Stream<Path> walk = Files.walk(root.toPath())) {
				walk.filter(p -> p.toString().contains("res") &&
								p.toString().contains("values") &&
								p.toString().endsWith("strings.xml"))
						.forEach(path -> {
							try {
								updateSingleStringsFile(path, newName);
							} catch (IOException e) {
								appendToLog("Failed to patch: " + path.getFileName(), "error");
							}
						});
			}
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	public static boolean transferAndRenameIcon(String sourceImagePath, String targetDirPath) {
		if (sourceImagePath == null || targetDirPath == null) return false;
		try {
			Path source = Paths.get(sourceImagePath).toAbsolutePath().normalize();
			Path targetDirBase = Paths.get(targetDirPath).toAbsolutePath().normalize();

			Path finalTarget = targetDirPath.toLowerCase().endsWith(".png") ?
					targetDirBase : targetDirBase.resolve("apk_logo.png");

			Files.createDirectories(finalTarget.getParent());
			Files.copy(source, finalTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);

			return Files.exists(finalTarget) && Files.size(finalTarget) > 0;
		} catch (IOException e) {
			appendToLog("IO Error: " + e.getMessage(), "error");
			return false;
		}
	}

	private static void updateSingleStringsFile(Path filePath, String newName) throws IOException {
		byte[] bytes = Files.readAllBytes(filePath);
		CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPLACE)
				.onUnmappableCharacter(CodingErrorAction.REPLACE);

		String content = decoder.decode(ByteBuffer.wrap(bytes)).toString();
		String regex = "(<string\\s+[^>]*name=\"app_name\"[^>]*>).*?(</string>)";
		Pattern pattern = Pattern.compile(regex, Pattern.DOTALL);
		Matcher matcher = pattern.matcher(content);

		if (matcher.find()) {
			String updatedContent = matcher.replaceAll("$1" + Matcher.quoteReplacement(newName) + "$2");
			Files.writeString(filePath, updatedContent, StandardCharsets.UTF_8);
		}
	}

	public static void deleteDirectoryContents(Path path) {
		try {
			if (Files.exists(path) && Files.isDirectory(path)) {
				Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
					@Override
					public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
						Files.delete(file);
						return FileVisitResult.CONTINUE;
					}
					@Override
					public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
						if (!dir.equals(path)) {
							Files.delete(dir);
						}
						return FileVisitResult.CONTINUE;
					}
				});
			}
		} catch (IOException e) {
			appendToLog("Cleanup error: " + e.getMessage(), "error");
		}
	}
}