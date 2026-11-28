package genesys.anvil_logic.modules.adb_operations;

import javax.swing.*;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.*;
import com.android.ddmlib.*;

import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.dnd.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static genesys.anvil_logic.modules.adb_operations.adb_apk_sender.INTERNAL_ROOTS;
import static spawner.main_frame.appendToLog;
import static spawner.main_frame.mainFrameInstance;

public class adb_explorer {

    public static final String PLACEHOLDER_NODE = "Loading...";

    public static JTree deviceTree;
    public static DefaultTreeModel treeModel;
    public static DefaultMutableTreeNode rootNode;
    public static JLabel statusLabel;
    public static JProgressBar progressBar;
    public static JPanel adb_panel;
    public static JButton cancelBtn;
    private static volatile Thread currentTaskThread;
    private static volatile GlobalSyncProgressMonitor currentMonitor;

    // Per-serial device node map (single-parallel device handling, no full-tree rebuild)
    private static final Map<String, DefaultMutableTreeNode> deviceNodes = new ConcurrentHashMap<>();
    private static boolean explorerListenerRegistered = false;

    // Wrapper to give roots a friendly name
    // Outermost border styling - matches AVD Integrity Auto-Bypass RoundedCard (handle_avd_integrity_bypass.java:155,1641)
    private static final Color ACCENT = new Color(0x7367F0);

    public static class NamedFileEntry {
        private final FileListingService.FileEntry entry;
        private final String displayName;

        public NamedFileEntry(FileListingService.FileEntry entry, String displayName) {
            this.entry = entry;
            this.displayName = displayName;
        }

        public FileListingService.FileEntry getEntry() { return entry; }
        public String getName() { return displayName; }
        public String getFullPath() { return entry.getFullPath(); }
        public boolean isDirectory() { return entry.isDirectory(); }
    }

    // Drag and Drop Transferable class
    private static class FileTransferable implements Transferable {
        private final FileListingService.FileEntry entry;
        private final IDevice device;
        private final String path;
        private final boolean isUpload;

        public FileTransferable(FileListingService.FileEntry entry, IDevice device, String path, boolean isUpload) {
            this.entry = entry;
            this.device = device;
            this.path = path;
            this.isUpload = isUpload;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.javaFileListFlavor, DataFlavor.stringFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor) || DataFlavor.stringFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException, IOException {
            if (DataFlavor.javaFileListFlavor.equals(flavor)) {
                if (isUpload && entry != null && entry.isDirectory()) {
                    return List.of(new File(path));
                }
            } else if (DataFlavor.stringFlavor.equals(flavor)) {
                return path;
            }
            throw new UnsupportedFlavorException(flavor);
        }
    }

    // ==========================================================
    // UI BUILDER
    // ==========================================================

    public static JPanel build_adb_explorer_panel() {
        adb_panel = new JPanel(new GridBagLayout());
        adb_panel.setOpaque(false);
        adb_panel.setBorder(new EmptyBorder(4, 8, 4, 8));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.weightx = 1;

        // Row 0: Hint label + Refresh buttons
        JLabel hintLabel = new JLabel("Connect a device via the ADB Connection panel to browse its files here.");
        hintLabel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
        JButton refreshBtn = new JButton("Refresh Devices");
        refreshBtn.setToolTipText("Re-scan for connected devices and load them.");
        refreshBtn.addActionListener(e -> adb_connector.refreshDevices());
        JButton refreshFilesBtn = new JButton("Refresh Files");
        refreshFilesBtn.setToolTipText("Reload the selected device or folder from the phone - picks up files added, changed or deleted on the device");
        refreshFilesBtn.addActionListener(e -> refreshSelectedNode());
        JPanel headerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        headerActions.setOpaque(false);
        headerActions.add(refreshFilesBtn);
        headerActions.add(refreshBtn);
        JPanel headerRow = new JPanel(new BorderLayout(10, 0));
        headerRow.add(hintLabel, BorderLayout.CENTER);
        headerRow.add(headerActions, BorderLayout.EAST);
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 3; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weighty = 0;
        adb_panel.add(headerRow, gbc);

        // Row 1: Tree View
        rootNode = new DefaultMutableTreeNode("ADB Devices (Offline)");
        treeModel = new DefaultTreeModel(rootNode);
        deviceTree = new JTree(treeModel);
        deviceTree.setShowsRootHandles(true);
        deviceTree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        deviceTree.setCellRenderer(new FileTreeCellRenderer());
        deviceTree.addTreeWillExpandListener(new FileExplorerExpansionListener());

        setupDragAndDrop();

        JScrollPane tree_scroll = new JScrollPane(deviceTree);
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 3; gbc.weighty = 1; gbc.fill = GridBagConstraints.BOTH;
        adb_panel.add(tree_scroll, gbc);

        gbc.weighty = 0; gbc.fill = GridBagConstraints.HORIZONTAL;

        // Row 2: Status label
        statusLabel = new JLabel("Status: Idle. Waiting for a device connection.");
        statusLabel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3;
        adb_panel.add(statusLabel, gbc);

        // Row 3: Progress Bar + Cancel Button
        JPanel progressPanel = new JPanel(new BorderLayout(5, 0));
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);
        progressPanel.add(progressBar, BorderLayout.CENTER);
        cancelBtn = new JButton("Cancel");
        cancelBtn.setVisible(false);
        cancelBtn.addActionListener(e -> cancelCurrentOperation());
        progressPanel.add(cancelBtn, BorderLayout.EAST);
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 3;
        adb_panel.add(progressPanel, gbc);

        // ==========================================================
        // LISTENERS
        // ==========================================================

        deviceTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!deviceTree.isEnabled()) return;

                TreePath path = deviceTree.getPathForLocation(e.getX(), e.getY());
                if (path == null) return;

                if (SwingUtilities.isRightMouseButton(e)) {
                    if (!deviceTree.isPathSelected(path)) {
                        deviceTree.setSelectionPath(path);
                    }
                    TreePath[] selectedPaths = deviceTree.getSelectionPaths();
                    if (selectedPaths == null || selectedPaths.length == 0) return;
                    DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                    IDevice device = find_device_for_node(node);
                    if (device == null) return;
                    showContextMenu(e, device, selectedPaths);
                    return;
                }

                deviceTree.setSelectionPath(path);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && !SwingUtilities.isRightMouseButton(e)) {
                    TreePath path = deviceTree.getPathForLocation(e.getX(), e.getY());
                    if (path == null) return;

                    DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                    Object obj = node.getUserObject();

                    FileListingService.FileEntry entry = null;
                    if (obj instanceof FileListingService.FileEntry fe) entry = fe;
                    else if (obj instanceof NamedFileEntry ne) entry = ne.getEntry();

                    if (entry != null && !entry.isDirectory() && entry.getName().toLowerCase().endsWith(".apk")) {
                        IDevice device = find_device_for_node(node);
                        if (device != null) {
                            int confirm = JOptionPane.showConfirmDialog(mainFrameInstance, "Install " + entry.getName() + "?", "Confirm Install", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                            if (confirm == JOptionPane.YES_OPTION) {
                                installApk(device, entry.getFullPath(), node);
                            }
                        }
                    }
                }
            }
        });

        // Subscribe to connection events so this panel renders the explorer tree.
        // All connection logic lives in `adb_connector`; this panel only does file work.
        if (!explorerListenerRegistered) {
            explorerListenerRegistered = true;
            adb_connector.registerDeviceConnectionListener(new adb_connector.DeviceConnectionListener() {
                @Override
                public void deviceOnline(IDevice device) {
                    if (adb_panel != null) handleDeviceOnline(device);
                }

                @Override
                public void deviceOffline(IDevice device) {
                    if (adb_panel != null) removeDeviceNode(device);
                }

                @Override
                public void statusChanged(String statusText, String rootObjectText) {
                    if (adb_panel != null) updateUI(statusText, rootObjectText);
                }

                @Override
                public void busyChanged(boolean busy) {
                }
            });
        }

        // Auto-bring up the bridge so devices already connected (USB or from a
        // previous session) appear in the tree without pressing any button.
        adb_connector.autoInitialize();

        // Wrap in the shared app_theme card (spawner.app_theme.RoundedCard).
        spawner.app_theme.RoundedCard frame = new spawner.app_theme.RoundedCard(16, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder());
        JLabel frameTitle = new JLabel("ADB File Explorer");
        frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 17));
        frameTitle.setForeground(spawner.app_theme.text());
        frame.add(frameTitle, BorderLayout.NORTH);
        frame.add(adb_panel, BorderLayout.CENTER);
        return frame;
    }

    // Card styling lives in spawner.app_theme (single source of truth).

    private static void setupDragAndDrop() {
        // Enable drag FROM tree (download)
        DragSource dragSource = DragSource.getDefaultDragSource();
        dragSource.createDefaultDragGestureRecognizer(deviceTree, DnDConstants.ACTION_COPY, new DragGestureListener() {
            @Override
            public void dragGestureRecognized(DragGestureEvent event) {
                TreePath path = deviceTree.getSelectionPath();
                if (path == null) return;

                DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                Object obj = node.getUserObject();

                FileListingService.FileEntry entry = null;
                if (obj instanceof FileListingService.FileEntry fe) entry = fe;
                else if (obj instanceof NamedFileEntry ne) entry = ne.getEntry();

                if (entry == null) return;

                IDevice device = find_device_for_node(node);
                if (device == null) return;

                FileTransferable transferable = new FileTransferable(entry, device, entry.getFullPath(), false);
                String entryName = entry.getName();
                event.startDrag(DragSource.DefaultCopyDrop, transferable, new DragSourceAdapter() {
                    @Override
                    public void dragDropEnd(DragSourceDropEvent dsde) {
                        if (dsde.getDropSuccess()) {
                            appendToLog("[DRAG] Download initiated for: " + entryName, "info");
                        }
                    }
                });
            }
        });

        // Enable drop TO tree (upload)
        new DropTarget(deviceTree, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent dtde) {
                try {
                    dtde.acceptDrop(DnDConstants.ACTION_COPY);
                    Transferable transferable = dtde.getTransferable();

                    if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        @SuppressWarnings("unchecked")
                        List<File> files = (List<File>) transferable.getTransferData(DataFlavor.javaFileListFlavor);

                        TreePath path = deviceTree.getSelectionPath();
                        if (path == null) return;

                        DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                        IDevice device = find_device_for_node(node);
                        String targetPath = getNodePath(node);

                        if (device != null && targetPath != null) {
                            for (File file : files) {
                                String remoteDest = targetPath + (targetPath.endsWith("/") ? "" : "/") + file.getName();
                                appendToLog("[DRAG] Uploading: " + file.getAbsolutePath() + " -> " + remoteDest, "info");
                                if (file.isDirectory()) {
                                    push_directory(device, file.getAbsolutePath(), remoteDest, node);
                                } else {
                                    push_file(device, file.getAbsolutePath(), remoteDest, node);
                                }
                            }
                        }
                    }
                    dtde.dropComplete(true);
                } catch (Exception ex) {
                    appendToLog("[DRAG] Drop failed: " + ex.getMessage(), "error");
                    dtde.dropComplete(false);
                }
            }
        });
    }

    private static String getNodePath(DefaultMutableTreeNode node) {
        Object obj = node.getUserObject();
        if (obj instanceof FileListingService.FileEntry fe) return fe.getFullPath();
        if (obj instanceof NamedFileEntry ne) return ne.getFullPath();
        return null;
    }

    private static void showContextMenu(MouseEvent e, IDevice device, TreePath[] selectedPaths) {
        JPopupMenu menu = new JPopupMenu();
        int count = selectedPaths.length;
        boolean single = count == 1;

        DefaultMutableTreeNode singleNode = (DefaultMutableTreeNode) selectedPaths[0].getLastPathComponent();
        FileListingService.FileEntry singleEntry = extractEntry(singleNode);

        // --- Download ---
        if (single) {
            JMenuItem downloadItem = new JMenuItem("Download" + (singleEntry != null && singleEntry.isDirectory() ? " (folder)" : ""));
            final FileListingService.FileEntry dlEntry = singleEntry;
            downloadItem.addActionListener(ev -> {
                if (dlEntry == null) return;
                JFileChooser chooser = genesys.memory.local_storage.chooser(
                        spawner.main_frame.cacheManager.read_from_cache("adb_last_download_dir"),
                        JFileChooser.FILES_ONLY, "Save downloaded file");
                chooser.setSelectedFile(new File(sanitizeLocalFileName(dlEntry.getName())));
                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                    spawner.main_frame.cacheManager.write_to_cache("adb_last_download_dir",
                            chooser.getSelectedFile().getAbsolutePath());
                    pull_directory(device, dlEntry.getFullPath(), chooser.getSelectedFile().getAbsolutePath());
                }
            });
            menu.add(downloadItem);
        } else {
            JMenuItem downloadMulti = new JMenuItem("Download " + count + " items");
            downloadMulti.addActionListener(ev -> {
                JFileChooser chooser = genesys.memory.local_storage.chooser(
                        spawner.main_frame.cacheManager.read_from_cache("adb_last_download_dir"),
                        JFileChooser.DIRECTORIES_ONLY, "Select download folder");
                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                    spawner.main_frame.cacheManager.write_to_cache("adb_last_download_dir",
                            chooser.getSelectedFile().getAbsolutePath());
                    String baseDir = chooser.getSelectedFile().getAbsolutePath();
                    for (TreePath tp : selectedPaths) {
                        DefaultMutableTreeNode tn = (DefaultMutableTreeNode) tp.getLastPathComponent();
                        FileListingService.FileEntry fe = extractEntry(tn);
                        if (fe != null) {
                            String dest = baseDir + File.separator + sanitizeLocalFileName(fe.getName());
                            pull_directory(device, fe.getFullPath(), dest);
                        }
                    }
                }
            });
            menu.add(downloadMulti);
        }

        // --- Install APK(s) ---
        List<TreePath> apkPaths = new ArrayList<>();
        for (TreePath tp : selectedPaths) {
            DefaultMutableTreeNode tn = (DefaultMutableTreeNode) tp.getLastPathComponent();
            FileListingService.FileEntry fe = extractEntry(tn);
            if (fe != null && !fe.isDirectory() && fe.getName().toLowerCase().endsWith(".apk")) {
                apkPaths.add(tp);
            }
        }
        if (!apkPaths.isEmpty()) {
            JMenuItem installItem = new JMenuItem("Install " + apkPaths.size() + " APK(s)");
            installItem.addActionListener(ev -> {
                int confirm = JOptionPane.showConfirmDialog(mainFrameInstance, "Install " + apkPaths.size() + " APK(s)?", "Confirm Install", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (confirm == JOptionPane.YES_OPTION) {
                    for (TreePath tp : apkPaths) {
                        DefaultMutableTreeNode tn = (DefaultMutableTreeNode) tp.getLastPathComponent();
                        FileListingService.FileEntry fe = extractEntry(tn);
                        if (fe != null) installApk(device, fe.getFullPath(), tn);
                    }
                }
            });
            menu.add(installItem);
        }

        // --- Upload (only if a single directory is selected) ---
        if (single && singleEntry != null && singleEntry.isDirectory()) {
            JMenuItem uploadItem = new JMenuItem("Upload Here");
            uploadItem.addActionListener(ev -> {
                try {
                    JFileChooser fc = genesys.memory.local_storage.chooser(
                            spawner.main_frame.cacheManager.read_from_cache("adb_last_upload_dir"),
                            JFileChooser.FILES_AND_DIRECTORIES, "Select files to upload");
                    fc.setMultiSelectionEnabled(true);
                    if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        spawner.main_frame.cacheManager.write_to_cache("adb_last_upload_dir",
                                fc.getSelectedFile().getAbsolutePath());
                        File[] selectedFiles = fc.getSelectedFiles();
                        if (selectedFiles.length == 0) selectedFiles = new File[]{fc.getSelectedFile()};
                        for (File localFile : selectedFiles) {
                            String remoteDest = singleEntry.getFullPath() + "/" + localFile.getName();
                            if (localFile.isDirectory()) {
                                push_directory(device, localFile.getAbsolutePath(), remoteDest, singleNode);
                            } else {
                                push_file(device, localFile.getAbsolutePath(), remoteDest, singleNode);
                            }
                        }
                    }
                } catch (Exception ex) {
                    appendToLog("Upload Error: " + ex.getMessage(), "error");
                }
            });
            menu.add(uploadItem);
        }

        // --- Refresh from device (single device node or directory) ---
        if (single && (singleEntry == null || singleEntry.isDirectory())) {
            JMenuItem refreshItem = new JMenuItem(singleEntry == null ? "Refresh Device" : "Refresh Folder");
            refreshItem.setToolTipText("Reload this listing from the phone");
            refreshItem.addActionListener(ev -> refreshSelectedNode());
            menu.add(refreshItem);
        }

        // Delete (multi or single)
        menu.addSeparator();
        JMenuItem deleteItem = new JMenuItem("Delete " + (single ? singleEntry != null ? singleEntry.getName() : "" : count + " items"));
        deleteItem.addActionListener(ev -> {
            String msg = single ? "Delete " + (singleEntry != null ? singleEntry.getName() : "") + "?" : "Delete " + count + " selected items?";
            int confirm = JOptionPane.showConfirmDialog(mainFrameInstance, msg, "Confirm Delete", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                for (TreePath tp : selectedPaths) {
                    DefaultMutableTreeNode tn = (DefaultMutableTreeNode) tp.getLastPathComponent();
                    FileListingService.FileEntry fe = extractEntry(tn);
                    if (fe != null) delete_remote_object(device, fe.getFullPath(), tn);
                }
            }
        });
        menu.add(deleteItem);

        menu.show(deviceTree, e.getX(), e.getY());
    }

    private static FileListingService.FileEntry extractEntry(DefaultMutableTreeNode node) {
        Object obj = node.getUserObject();
        if (obj instanceof FileListingService.FileEntry fe) return fe;
        if (obj instanceof NamedFileEntry ne) return ne.getEntry();
        return null;
    }

    // ==========================================================
    // APK INSTALLATION
    // ==========================================================

    public static void installApk(IDevice device, String apkPath, DefaultMutableTreeNode node) {
        set_ui_locked(true);

        Thread worker = new Thread(() -> {
            currentTaskThread = Thread.currentThread();
            GlobalSyncProgressMonitor monitor = null;
            try {
                appendToLog("[INSTALL] Installing APK: " + apkPath, "info");

                SwingUtilities.invokeLater(() -> {
                    progressBar.setVisible(true);
                    progressBar.setIndeterminate(true);
                    progressBar.setString("Installing APK...");
                });

                String tempDir = System.getProperty("java.io.tmpdir");
                String tempApkPath = tempDir + File.separator + "temp_install.apk";

                SyncService sync = device.getSyncService();
                if (sync == null) throw new Exception("SyncService unavailable");

                monitor = new GlobalSyncProgressMonitor(true);
                sync.pullFile(apkPath, tempApkPath, monitor);
                sync.close();

                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

                try {
                    device.installPackage(tempApkPath, true, new String[]{"-r", "-d"});
                    new File(tempApkPath).delete();
                    appendToLog("[INSTALL] Success: " + apkPath, "result");
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(mainFrameInstance, "APK Installed Successfully!\n" + apkPath);
                        progressBar.setVisible(false);
                        cancelBtn.setVisible(false);
                    });
                } catch (Exception installEx) {
                    new File(tempApkPath).delete();
                    appendToLog("[INSTALL] Failed: " + installEx.getMessage(), "error");
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(mainFrameInstance, "Install Failed:\n" + installEx.getMessage(), "Install Error", JOptionPane.ERROR_MESSAGE);
                        progressBar.setVisible(false);
                        cancelBtn.setVisible(false);
                    });
                }

            } catch (Exception e) {
                if (!(e instanceof InterruptedException) && !Thread.currentThread().isInterrupted()) {
                    appendToLog("[INSTALL] Error: " + e.getMessage(), "error");
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(mainFrameInstance, "Install Error: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                        progressBar.setVisible(false);
                        cancelBtn.setVisible(false);
                    });
                }
            } finally {
                currentTaskThread = null;
                currentMonitor = null;
                set_ui_locked(false);
            }
        }, "adb-install");
        currentTaskThread = worker;
        worker.start();
    }

    // ==========================================================
    // DEVICE TREE INTEGRATION (connection logic lives in adb_connector)
    // ==========================================================

    /**
     * Called by adb_connector when a device comes ONLINE. This panel only
     * renders the model + tree node for that device; tracking/state belongs
     * to the connector.
     */
    private static void handleDeviceOnline(IDevice device) {
        final String serial = device.getSerialNumber();
        if (serial == null || serial.isEmpty()) return;

        new Thread(() -> {
            String model = "";
            try {
                String m = device.getSystemProperty("ro.product.model").get(adb_connector.ADB_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                if (m != null) model = m;
            } catch (Exception ignored) {
            }
            final String fModel = model;
            SwingUtilities.invokeLater(() -> addOrRefreshDeviceNode(device, serial, fModel));
        }, "adb-model-" + serial).start();
    }

    /**
     * Called by adb_connector when a device goes OFFLINE. Clears its tree node.
     */
    private static void removeDeviceNode(IDevice device) {
        SwingUtilities.invokeLater(() -> {
            statusLabel.setText("Device " + device.getSerialNumber() + " disconnected.");
            exploringSerials.remove(device.getSerialNumber());
            DefaultMutableTreeNode node = deviceNodes.remove(device.getSerialNumber());
            if (node != null) {
                rootNode.remove(node);
                treeModel.reload(rootNode);
            }
        });
    }

    private static final Set<String> exploringSerials = ConcurrentHashMap.newKeySet();

    private static void addOrRefreshDeviceNode(IDevice device, String serial, String model) {

        String name = serial + (model.isEmpty() ? "" : " (" + model + ")");
        DefaultMutableTreeNode node = deviceNodes.get(serial);

        if (node == null) {
            node = new DefaultMutableTreeNode(name);
            node.setUserObject(serial);
            rootNode.add(node);
            deviceNodes.put(serial, node);
            statusLabel.setText("Device " + name + " is Online.");
            treeModel.reload(rootNode);
        } else {

            boolean alreadyPopulated = node.getChildCount() > 1
                    || (node.getChildCount() == 1 && !isPlaceholderNode(node.getFirstChild()));

            if (alreadyPopulated) {
                return;
            }

            node.removeAllChildren();
            node.add(new DefaultMutableTreeNode(PLACEHOLDER_NODE));
            treeModel.reload(node);

        }
        if (exploringSerials.add(serial)) {
            final DefaultMutableTreeNode fNode = node;
            new Thread(() -> {
                try {
                    exploreDeviceRoot(device, fNode);
                } finally {
                    exploringSerials.remove(serial);
                }
            }, "adb-explore-" + serial).start();
        }
    }

    public static void exploreDeviceRoot(IDevice device, DefaultMutableTreeNode deviceNode) {
        boolean foundAny = false;

        for (String rootPath : INTERNAL_ROOTS) {
            System.out.println("Currently checking known android root paths: "+rootPath);
            try {
                if (checkPathExists(device, rootPath)) {
                    FileListingService.FileEntry entry = getFileEntryByPath(device, rootPath);
                    addRootNode(deviceNode, entry, "Internal Storage");
                    foundAny = true;
                    break;
                }
            } catch (Exception e) {
                System.err.println("Problem with adb explorer: "+e);
            }
        }

        System.out.println("Currently checking via file listing service");
        try {
            FileListingService.FileEntry storageRoot = getFileEntryByPath(device, "/storage");
            if (storageRoot != null && storageRoot.isDirectory()) {
                FileListingService.FileEntry[] children = device.getFileListingService().getChildrenSync(storageRoot);
                for (FileListingService.FileEntry child : children) {
                    String name = child.getName();
                    if (!name.equals("emulated") && !name.equals("self") && !name.equals(".") && !name.equals("..") && !name.equals("knox-emulated")) {
                        addRootNode(deviceNode, child, "External Storage (" + name + ")");
                        foundAny = true;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Problem with adb explorer: "+e);
        }

        if (!foundAny) {
            SwingUtilities.invokeLater(() -> {
                deviceNode.add(new DefaultMutableTreeNode("No accessible storage found."));
                treeModel.reload(deviceNode);
            });
        } else {
            SwingUtilities.invokeLater(() -> treeModel.reload(deviceNode));
        }
    }

    private static void addRootNode(DefaultMutableTreeNode deviceNode, FileListingService.FileEntry entry, String label) {
        SwingUtilities.invokeLater(() -> {
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(label);
            node.setUserObject(new NamedFileEntry(entry, label));
            node.add(new DefaultMutableTreeNode(PLACEHOLDER_NODE));
            deviceNode.add(node);
        });
    }

    public static boolean checkPathExists(IDevice device, String path) {
        try {
            System.out.println("Confirming remote device : "+device);
            System.out.println("Confirming remote path   : "+path);
            FileListingService.FileEntry entry = getFileEntryByPath(device, path);
            return entry != null && entry.isDirectory();
        } catch (Exception e) { return false; }
    }

    public static void loadDirectoryChildren(IDevice device, DefaultMutableTreeNode parentNode, String remotePath) {
        SwingUtilities.invokeLater(() -> {
            if (adb_panel != null) adb_panel.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        });

        try {
            String cleanPath = unescapeRemotePath(remotePath);
            FileListingService.FileEntry dirEntry = getFileEntryByPath(device, cleanPath);

            if (dirEntry == null || !dirEntry.isDirectory()) {
                SwingUtilities.invokeLater(() -> {
                    parentNode.removeAllChildren();
                    parentNode.add(new DefaultMutableTreeNode("Empty or Access Denied"));
                    treeModel.reload(parentNode);
                    if (adb_panel != null) adb_panel.setCursor(Cursor.getDefaultCursor());
                });
                return;
            }

            FileListingService.FileEntry[] childrenArr = device.getFileListingService().getChildrenSync(dirEntry);

            if (childrenArr == null) {
                SwingUtilities.invokeLater(() -> {
                    parentNode.removeAllChildren();
                    parentNode.add(new DefaultMutableTreeNode("Permission Denied"));
                    treeModel.reload(parentNode);
                    if (adb_panel != null) adb_panel.setCursor(Cursor.getDefaultCursor());
                });
                return;
            }

            List<FileListingService.FileEntry> children = List.of(childrenArr);

            SwingUtilities.invokeLater(() -> {
                parentNode.removeAllChildren();

                if (children.isEmpty()) {
                    parentNode.add(new DefaultMutableTreeNode("Folder is Empty"));
                } else {
                    children.stream()
                            .sorted((o1, o2) -> {
                                if (o1.isDirectory() && !o2.isDirectory()) return -1;
                                if (!o1.isDirectory() && o2.isDirectory()) return 1;
                                return o1.getName().compareToIgnoreCase(o2.getName());
                            })
                            .forEach(child -> {
                                if (child.getName().equals(".") || child.getName().equals("..")) return;

                                String nodeText = unescapeRemotePath(child.getName());

                                if (!child.isDirectory()) {
                                    nodeText += " (" + formatFileSize(Long.parseLong(child.getSize())) + ")";
                                }

                                DefaultMutableTreeNode childNode = new DefaultMutableTreeNode(nodeText);
                                childNode.setUserObject(child);

                                if (child.isDirectory()) {
                                    childNode.add(new DefaultMutableTreeNode(PLACEHOLDER_NODE));
                                }
                                parentNode.add(childNode);
                            });
                }

                treeModel.reload(parentNode);

                if (adb_panel != null) adb_panel.setCursor(Cursor.getDefaultCursor());
                deviceTree.expandPath(new TreePath(parentNode.getPath()));
            });

        } catch (Exception e) {
            SwingUtilities.invokeLater(() -> {
                parentNode.removeAllChildren();
                parentNode.add(new DefaultMutableTreeNode("Error: " + e.getMessage()));
                treeModel.reload(parentNode);
                if (adb_panel != null) adb_panel.setCursor(Cursor.getDefaultCursor());
            });
        }
    }

    public static FileListingService.FileEntry getFileEntryByPath(IDevice device, String path) throws Exception {
        FileListingService fileService = device.getFileListingService();

        FileListingService.FileEntry rootEntry = fileService.getRoot();
        if (rootEntry == null) return null;
        if (path == null || path.isEmpty() || path.equals("/")) return rootEntry;

        String cleanPath = unescapeRemotePath(path);
        if (cleanPath.endsWith("/")) cleanPath = cleanPath.substring(0, cleanPath.length() - 1);

        String[] parts = cleanPath.split("/");
        FileListingService.FileEntry current = rootEntry;

        for (String part : parts) {
            if (part.isEmpty()) continue;

            FileListingService.FileEntry[] children = fileService.getChildrenSync(current);
            if (children == null) return null;

            boolean found = false;
            for (FileListingService.FileEntry child : children) {
                String childName = unescapeRemotePath(child.getName());
                if (childName.equals(part)) {
                    current = child;
                    found = true;
                    break;
                }
            }
            if (!found) return null;
        }
        return current;
    }

    private static long getRemoteAvailableSpace(IDevice device, String remoteDir) {
        try {
            CollectingOutputReceiver receiver = new CollectingOutputReceiver();
            device.executeShellCommand("df -k \"" + remoteDir + "\" 2>/dev/null", receiver);
            String output = receiver.getOutput().trim();
            String[] lines = output.split("\n");
            if (lines.length >= 2) {
                String lastLine = lines[lines.length - 1];
                String[] parts = lastLine.split("\\s+");
                if (parts.length >= 4) {
                    return Long.parseLong(parts[3]) * 1024L;
                }
            }
        } catch (Exception e) {
            appendToLog("Could not check device available space: " + e.getMessage(), "debug");
        }
        return -1L;
    }

    public static String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        int exp = (int) (Math.log(size) / Math.log(1024));
        String pre = ("KMGTPE").charAt(exp - 1) + "";
        return String.format("%.1f %sB", size / Math.pow(1024, exp), pre);
    }

    public static void updateUI(String statusText, String rootObjectText) {
        SwingUtilities.invokeLater(() -> {
            statusLabel.setText(statusText);
            if (rootObjectText != null) {
                rootNode.setUserObject(rootObjectText);
                treeModel.reload(rootNode);
            }
        });
    }

    public static void set_ui_locked(boolean isBusy) {
        SwingUtilities.invokeLater(() -> {
            deviceTree.setEnabled(!isBusy);
            if (adb_panel != null) adb_panel.setCursor(Cursor.getPredefinedCursor(isBusy ? Cursor.WAIT_CURSOR : Cursor.DEFAULT_CURSOR));
            progressBar.setVisible(isBusy);
            cancelBtn.setVisible(isBusy);
            if (isBusy) {
                progressBar.setValue(0);
                progressBar.setString("Preparing...");
            }
        });
    }

    public static void push_file(IDevice device, String localPath, String remotePath, DefaultMutableTreeNode parentNode) {
        set_ui_locked(true);

        Thread worker = new Thread(() -> {
            currentTaskThread = Thread.currentThread();
            SyncService sync = null;
            GlobalSyncProgressMonitor monitor = null;
            try {
                File localFile = new File(localPath);
                if (localFile.isDirectory()) {
                    appendToLog("[REDIRECT] " + localPath + " is a directory, using folder upload.", "debug");
                    SwingUtilities.invokeLater(() -> set_ui_locked(false));
                    push_directory(device, localPath, remotePath, parentNode);
                    return;
                }
                long fileSize = localFile.length();

                String parentDir = remotePath.substring(0, remotePath.lastIndexOf('/'));
                long available = getRemoteAvailableSpace(device, parentDir);
                if (available >= 0 && fileSize > available) {
                    String msg = "Not enough space on device. Need " + formatFileSize(fileSize) + ", available " + formatFileSize(available);
                    appendToLog("Upload cancelled: " + msg, "error");
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrameInstance, msg, "Insufficient Space", JOptionPane.ERROR_MESSAGE));
                    return;
                }

                monitor = new GlobalSyncProgressMonitor(fileSize);
                SwingUtilities.invokeLater(() -> {
                    progressBar.setVisible(true);
                    progressBar.setValue(0);
                    progressBar.setString("Uploading: " + localFile.getName());
                });

                sync = device.getSyncService();
                if (sync == null) throw new Exception("Sync Service unavailable");

                String rawRemotePath = unescapeRemotePath(remotePath);
                sync.pushFile(localFile.getAbsolutePath(), rawRemotePath, monitor);

                if (!currentTaskThread.isInterrupted()) {
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setValue(100);
                        progressBar.setString("Upload Complete");
                        if (parentNode != null) {
                            String path = getNodePath(parentNode);
                            if (path != null) {
                                IDevice dev = find_device_for_node(parentNode);
                                if (dev != null) loadDirectoryChildren(dev, parentNode, path);
                            }
                        }
                        JOptionPane.showMessageDialog(mainFrameInstance, "Upload Complete: " + localFile.getName());
                    });
                }

            } catch (Exception e) {
                if (!(e instanceof InterruptedException) && !Thread.currentThread().isInterrupted() && !(monitor != null && monitor.isCanceled())) {
                    appendToLog("Upload failed: " + e.getMessage(), "error");
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrameInstance, "Upload Failed: " + e.getMessage()));
                }
            } finally {
                if (sync != null) sync.close();
                currentTaskThread = null;
                currentMonitor = null;
                set_ui_locked(false);
            }
        }, "adb-push");
        currentTaskThread = worker;
        worker.start();
    }

    // ==========================================================
    // PROGRESS MONITOR
    // ==========================================================

    private static void cancelCurrentOperation() {
        appendToLog("[CANCEL] Cancelling current operation...", "important");
        if (currentMonitor != null) currentMonitor.cancel();
        if (currentTaskThread != null && currentTaskThread.isAlive()) {
            currentTaskThread.interrupt();
        }
        SwingUtilities.invokeLater(() -> {
            progressBar.setVisible(false);
            cancelBtn.setVisible(false);
            set_ui_locked(false);
            currentTaskThread = null;
            currentMonitor = null;
        });
    }

    public static class GlobalSyncProgressMonitor implements SyncService.ISyncProgressMonitor {
        private final long totalBatchSize;
        private long totalBytesTransferred = 0;
        private boolean isIndeterminate = false;
        private volatile boolean cancelled = false;

        public GlobalSyncProgressMonitor(long totalBatchSize) {
            this.totalBatchSize = totalBatchSize;
            currentMonitor = this;
        }

        public GlobalSyncProgressMonitor(boolean isIndeterminate) {
            this.totalBatchSize = 0;
            this.isIndeterminate = isIndeterminate;
            currentMonitor = this;
        }

        public void cancel() { this.cancelled = true; }

        @Override public void start(int totalWork) { }
        @Override public void stop() { }
        @Override public boolean isCanceled() { return cancelled; }
        @Override public void startSubTask(String name) { }

        @Override
        public void advance(int work) {
            totalBytesTransferred += work;

            if (isIndeterminate) {
                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(true);
                    progressBar.setString("Transferred: " + formatFileSize(totalBytesTransferred));
                });
                return;
            }

            int percent = (totalBatchSize > 0) ? (int) ((totalBytesTransferred * 100) / totalBatchSize) : 0;
            if (percent > 100) percent = 100;

            final int finalPercent = percent;
            SwingUtilities.invokeLater(() -> {
                progressBar.setValue(finalPercent);
                progressBar.setString("Transferring: " + finalPercent + "% (" + formatFileSize(totalBytesTransferred) + ")");
            });
        }
    }

    // ==========================================================
    // PULL DIRECTORY
    // ==========================================================

    public static void pull_directory(IDevice device, String remote_path, String local_path) {
        set_ui_locked(true);

        Thread worker = new Thread(() -> {
            currentTaskThread = Thread.currentThread();
            SyncService sync = null;
            GlobalSyncProgressMonitor monitor = null;
            try {
                appendToLog("--- INITIATING DOWNLOAD ---", "debug");
                appendToLog("Source: " + remote_path, "debug");

                File localFile = new File(local_path);
                String safeLocalName = sanitizeLocalFileName(localFile.getName());
                String safeLocalPath = new File(localFile.getParent(), safeLocalName).getAbsolutePath();

                appendToLog("Destination: " + safeLocalPath, "debug");

                FileListingService.FileEntry rootEntry = getFileEntryByPath(device, remote_path);
                if (rootEntry == null) throw new Exception("Remote object doesn't exist!");

                sync = device.getSyncService();
                if (sync == null) throw new Exception("SyncService is unavailable.");

                monitor = new GlobalSyncProgressMonitor(true);
                SwingUtilities.invokeLater(() -> {
                    progressBar.setVisible(true);
                    progressBar.setIndeterminate(true);
                    progressBar.setString("Downloading: " + rootEntry.getName());
                });

                recursive_pull_optimized(device, sync, rootEntry, safeLocalPath, monitor);

                if (!currentTaskThread.isInterrupted()) {
                    appendToLog("DOWNLOAD COMPLETE: " + remote_path, "result");
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setIndeterminate(false);
                        progressBar.setValue(100);
                        progressBar.setString("Success");
                        JOptionPane.showMessageDialog(mainFrameInstance, "Download Finished Successfully.");
                    });
                }

            } catch (Exception e) {
                if (!(e instanceof InterruptedException) && !Thread.currentThread().isInterrupted() && !(monitor != null && monitor.isCanceled())) {
                    appendToLog("DOWNLOAD ERROR: " + e.getMessage(), "error");
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrameInstance, "Download Failed: " + e.getMessage()));
                    e.printStackTrace();
                }
            } finally {
                if (sync != null) sync.close();
                currentTaskThread = null;
                currentMonitor = null;
                set_ui_locked(false);
            }
        }, "adb-pull");
        currentTaskThread = worker;
        worker.start();
    }

    private static void recursive_pull_optimized(IDevice device, SyncService sync, FileListingService.FileEntry entry, String local_path, GlobalSyncProgressMonitor monitor) throws Exception {
        if (entry.isDirectory()) {
            appendToLog("Processing Folder: " + entry.getName(), "debug");

            File localDir = new File(local_path);
            if (!localDir.exists()) {
                if (!localDir.mkdirs()) {
                    appendToLog("Warning: Could not create local directory: " + local_path, "error");
                }
            }

            FileListingService.FileEntry[] children = device.getFileListingService().getChildrenSync(entry);

            if (children != null) {
                for (FileListingService.FileEntry child : children) {
                    if (child.getName().equals(".") || child.getName().equals("..")) continue;

                    String safeChildName = sanitizeLocalFileName(child.getName());
                    String nextLocalPath = local_path + File.separator + safeChildName;
                    recursive_pull_optimized(device, sync, child, nextLocalPath, monitor);
                }
            }
        } else {
            String rawRemotePath = unescapeRemotePath(entry.getFullPath());
            String prettyName = sanitizeLocalFileName(entry.getName());
            appendToLog("Transferring File: " + prettyName, "debug");
            sync.pullFile(rawRemotePath, local_path, monitor);
        }
    }

    // ==========================================================
    // PUSH DIRECTORY
    // ==========================================================

    public static void push_directory(IDevice device, String local_path, String remote_path, DefaultMutableTreeNode parentNode) {
        set_ui_locked(true);

        Thread worker = new Thread(() -> {
            currentTaskThread = Thread.currentThread();
            SyncService sync = null;
            GlobalSyncProgressMonitor monitor = null;
            try {
                File localFile = new File(local_path);
                long totalSize = getLocalDirectorySize(localFile);

                String parentDir = remote_path.contains("/") ? remote_path.substring(0, remote_path.lastIndexOf('/')) : "/";
                long available = getRemoteAvailableSpace(device, parentDir);
                if (available >= 0 && totalSize > available) {
                    String msg = "Not enough space on device. Need " + formatFileSize(totalSize) + ", available " + formatFileSize(available);
                    appendToLog("Upload cancelled: " + msg, "error");
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrameInstance, msg, "Insufficient Space", JOptionPane.ERROR_MESSAGE));
                    return;
                }

                monitor = new GlobalSyncProgressMonitor(totalSize);
                SwingUtilities.invokeLater(() -> {
                    progressBar.setVisible(true);
                    progressBar.setValue(0);
                    progressBar.setString("Preparing Upload...");
                });

                sync = device.getSyncService();
                if (sync == null) throw new Exception("Sync Service unavailable.");

                recursive_push_robust(device, sync, localFile, remote_path, monitor);

                if (!currentTaskThread.isInterrupted()) {
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setValue(100);
                        progressBar.setString("Upload Complete");

                        if (parentNode != null) {
                            Object userObj = parentNode.getUserObject();
                            String path = null;
                            if (userObj instanceof FileListingService.FileEntry fe) path = fe.getFullPath();
                            else if (userObj instanceof NamedFileEntry ne) path = ne.getFullPath();
                            if (path != null) loadDirectoryChildren(device, parentNode, path);
                        }

                        JOptionPane.showMessageDialog(mainFrameInstance, "Upload Complete!");
                    });
                }

            } catch (Exception e) {
                if (!(e instanceof InterruptedException) && !Thread.currentThread().isInterrupted() && !(monitor != null && monitor.isCanceled())) {
                    appendToLog("Upload failed: " + e.getMessage(), "error");
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrameInstance, "Upload Failed: " + e.getMessage()));
                }
            } finally {
                if (sync != null) sync.close();
                currentTaskThread = null;
                currentMonitor = null;
                set_ui_locked(false);
            }
        }, "adb-push-dir");
        currentTaskThread = worker;
        worker.start();
    }

    private static void recursive_push_robust(IDevice device, SyncService sync, File localFile, String remotePath, GlobalSyncProgressMonitor monitor) throws Exception {
        if (localFile.isDirectory()) {
            String escapedPath = remotePath.replace("\"", "\\\"");
            device.executeShellCommand("mkdir -p \"" + escapedPath + "\"", new NullOutputReceiver());

            File[] children = localFile.listFiles();
            if (children != null) {
                for (File child : children) {
                    String childRemotePath = remotePath + "/" + child.getName();
                    recursive_push_robust(device, sync, child, childRemotePath, monitor);
                }
            }
        } else {
            String rawRemotePath = unescapeRemotePath(remotePath);
            sync.pushFile(localFile.getAbsolutePath(), rawRemotePath, monitor);
        }
    }

    // ==========================================================
    // DELETE REMOTE OBJECT
    // ==========================================================

    public static void delete_remote_object(IDevice device, String remote_path, DefaultMutableTreeNode node) {
        SwingUtilities.invokeLater(() -> set_ui_locked(true));

        new Thread(() -> {
            try {
                String escapedPath = remote_path.replace("\"", "\\\"");
                String command = "rm -rf \"" + escapedPath + "\"";
                appendToLog("Executing delete: " + command, "debug");

                CollectingOutputReceiver receiver = new CollectingOutputReceiver();
                device.executeShellCommand(command, receiver);

                CollectingOutputReceiver verifyReceiver = new CollectingOutputReceiver();
                device.executeShellCommand("ls -d \"" + escapedPath + "\"", verifyReceiver);
                String verifyOutput = verifyReceiver.getOutput().trim();

                boolean stillExists = verifyOutput.contains(remote_path) && !verifyOutput.contains("No such file");

                if (!stillExists) {
                    SwingUtilities.invokeLater(() -> {
                        DefaultMutableTreeNode parent = (DefaultMutableTreeNode) node.getParent();
                        if (parent != null) {
                            treeModel.removeNodeFromParent(node);
                            treeModel.reload(parent);
                        }
                        JOptionPane.showMessageDialog(mainFrameInstance, "Deleted successfully.");
                    });
                } else {
                    String error = verifyReceiver.getOutput();
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrameInstance, "Delete FAILED: " + error));
                }

            } catch (Exception ex) {
                appendToLog("Delete Error: " + ex.getMessage(), "error");
            } finally {
                SwingUtilities.invokeLater(() -> set_ui_locked(false));
            }
        }).start();
    }

    // ==========================================================
    // UTILITY METHODS
    // ==========================================================

    private static String unescapeRemotePath(String path) {
        if (path == null) return null;
        return path.replaceAll("\\\\(.)", "$1");
    }

    public static String sanitizeLocalFileName(String name) {
        if (name == null) return "";
        String unescaped = name.replaceAll("\\\\(.)", "$1");
        String sanitized = unescaped.replaceAll("[<>:\"/\\\\|?*]", "_");
        sanitized = sanitized.trim();
        if (sanitized.endsWith(".")) {
            sanitized = sanitized.substring(0, sanitized.length() - 1);
        }
        return sanitized;
    }

    private static long getLocalDirectorySize(File directory) {
        long length = 0;
        if (directory.isFile()) return directory.length();
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile()) length += file.length();
                else length += getLocalDirectorySize(file);
            }
        }
        return length;
    }

    // ==========================================================
    // HELPER CLASSES
    // ==========================================================

    public static class FileExplorerExpansionListener implements TreeWillExpandListener {
        @Override
        public void treeWillExpand(TreeExpansionEvent event) throws ExpandVetoException {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) event.getPath().getLastPathComponent();

            if (node.getChildCount() == 1 && isPlaceholderNode(node.getFirstChild())) {
                IDevice device = find_device_for_node(node);
                String path = null;
                Object userObj = node.getUserObject();

                if (userObj instanceof NamedFileEntry ne) path = ne.getFullPath();
                else if (userObj instanceof FileListingService.FileEntry fe) path = fe.getFullPath();

                if (device != null && path != null) {
                    final String finalPath = path;
                    new Thread(() -> loadDirectoryChildren(device, node, finalPath)).start();
                    throw new ExpandVetoException(event);
                }
            }
        }

        @Override
        public void treeWillCollapse(TreeExpansionEvent event) { }
    }

    public static boolean isPlaceholderNode(TreeNode node) {
        return node instanceof DefaultMutableTreeNode mutableNode && PLACEHOLDER_NODE.equals(mutableNode.getUserObject());
    }

    public static IDevice find_device_for_node(DefaultMutableTreeNode node) {
        TreeNode curr = node;
        while (curr != null) {
            if (curr instanceof DefaultMutableTreeNode n) {
                Object obj = n.getUserObject();
                if (obj instanceof String serial) {
                    IDevice device = adb_connector.getDeviceBySerial(serial);
                    if (device != null) return device;
                }
            }
            curr = ((DefaultMutableTreeNode) curr).getParent();
        }
        return null;
    }

    /**
     * Reloads the selected tree node straight from the device so file changes made
     * on the phone (new/removed/renamed files) show up without reconnecting.
     * Device node -> re-scan storage roots; folder -> re-list it; file -> re-list its parent.
     */
    public static void refreshSelectedNode() {
        if (deviceTree == null || treeModel == null) return;
        TreePath sel = deviceTree.getSelectionPath();
        if (sel == null) {
            if (statusLabel != null) statusLabel.setText("Select a device or folder in the tree, then press Refresh Files.");
            return;
        }
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) sel.getLastPathComponent();
        IDevice device = find_device_for_node(node);
        if (device == null) {
            if (statusLabel != null) statusLabel.setText("No connected device for the selected node.");
            return;
        }

        // Device root node: user object is its serial and it is tracked in deviceNodes
        if (deviceNodes.containsValue(node)) {
            final String serial = device.getSerialNumber();
            if (!exploringSerials.add(serial)) {
                if (statusLabel != null) statusLabel.setText("Already refreshing " + serial + "...");
                return;
            }
            node.removeAllChildren();
            node.add(new DefaultMutableTreeNode(PLACEHOLDER_NODE));
            treeModel.reload(node);
            if (statusLabel != null) statusLabel.setText("Refreshing " + serial + "...");
            new Thread(() -> {
                try {
                    exploreDeviceRoot(device, node);
                } finally {
                    exploringSerials.remove(serial);
                }
            }, "adb-refresh-" + serial).start();
            return;
        }

        Object userObj = node.getUserObject();
        String path = null;
        boolean isDir = false;
        if (userObj instanceof NamedFileEntry ne) { path = ne.getFullPath(); isDir = true; }
        else if (userObj instanceof FileListingService.FileEntry fe) { path = fe.getFullPath(); isDir = fe.isDirectory(); }

        DefaultMutableTreeNode targetNode = node;
        String targetPath = path;
        if (!isDir) {
            // File selected: refresh the containing folder instead
            DefaultMutableTreeNode parent = (DefaultMutableTreeNode) node.getParent();
            Object parentObj = parent != null ? parent.getUserObject() : null;
            if (parentObj instanceof NamedFileEntry pne) { targetNode = parent; targetPath = pne.getFullPath(); }
            else if (parentObj instanceof FileListingService.FileEntry pfe && pfe.isDirectory()) { targetNode = parent; targetPath = pfe.getFullPath(); }
            else { targetPath = null; }
        }
        if (targetPath == null) {
            if (statusLabel != null) statusLabel.setText("Nothing to refresh for this node.");
            return;
        }
        if (statusLabel != null) statusLabel.setText("Refreshing " + targetPath + "...");
        final DefaultMutableTreeNode fNode = targetNode;
        final String fPath = targetPath;
        new Thread(() -> loadDirectoryChildren(device, fNode, fPath), "adb-refresh-files").start();
    }

    public static class FileTreeCellRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
            JLabel label = (JLabel) super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) value;
            Object userObj = node.getUserObject();

            if (userObj instanceof FileListingService.FileEntry entry) {
                String cleanName = unescapeRemotePath(entry.getName());
                label.setText(cleanName);
                label.setIcon(entry.isDirectory() ? UIManager.getIcon("FileView.directoryIcon") : UIManager.getIcon("FileView.fileIcon"));
            } else if (userObj instanceof NamedFileEntry namedEntry) {
                label.setText(namedEntry.getName());
                label.setIcon(UIManager.getIcon("FileView.computerIcon"));
            }
            return label;
        }
    }
}