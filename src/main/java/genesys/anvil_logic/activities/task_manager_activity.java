package genesys.anvil_logic.activities;

import genesys.task_registry;
import spawner.app_theme;
import spawner.main_frame;
import spawner.main_panels_menu;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Task Manager view: every running process on the system (not just the ones
 * A.R.E.K launched), with elapsed time, CPU time and command line. Right-click
 * any row to end or restart it.
 */
public class task_manager_activity {

    private static DefaultTableModel processModel;
    private static JTable processTable;
    private static DefaultTableModel threadModel;
    private static JTable threadTable;
    private static JLabel heapLabel;
    private static JLabel processCountLabel;
    private static JLabel threadCountLabel;
    private static Timer refreshTimer;

    private static final String[] PROCESS_COLS = {"PID", "Name", "State", "Elapsed", "CPU", "User", "Command"};
    private static final String[] THREAD_COLS = {"Thread", "State", "Daemon", "Priority"};

    /** PID -> task id (registry) or -1 for an observed system process. */
    private static final Map<Long, Long> processRowIds = new ConcurrentHashMap<>();

    /** Context menu shown on right-click of a process row. */
    private static JPopupMenu processMenu;
    private static long menuTargetPid = -1;
    private static boolean menuTargetRegistry = false;

    public static JComponent build_panel() {
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        root.add(buildStats(), BorderLayout.NORTH);

        processModel = new DefaultTableModel(PROCESS_COLS, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        processTable = new JTable(processModel);
        processTable.setRowHeight(22);
        processTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        processTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        installProcessMenu();

        threadModel = new DefaultTableModel(THREAD_COLS, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        threadTable = new JTable(threadModel);
        threadTable.setRowHeight(21);
        threadTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        threadTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);

        JPanel processes = section("Running processes",
                "Every process on the system. Right-click a row to end it; restart is offered for tasks this kit launched.",
                processTable,
                row(refreshButton(), interruptThreadButton()),
                processCountLabel = hint(""));

        JPanel threads = section("JVM threads",
                "Worker threads inside this kit. Interrupt only when a task is stuck.",
                threadTable,
                row(),
                threadCountLabel = hint(""));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, processes, threads);
        split.setResizeWeight(0.58);
        split.setBorder(null);
        split.setOpaque(false);
        root.add(split, BorderLayout.CENTER);

        refresh();
        if (refreshTimer == null) {
            refreshTimer = new Timer(true);
            refreshTimer.schedule(new TimerTask() {
                @Override public void run() { refresh(); }
            }, 0, 1500);
        }
        return root;
    }

    private static JComponent buildStats() {
        JPanel stats = app_theme.glassPanel();
        stats.setLayout(new BorderLayout(12, 4));

        JLabel title = new JLabel("Task Manager");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(app_theme.text());
        title.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_TEXT);
        stats.add(title, BorderLayout.WEST);

        JPanel chips = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        chips.setOpaque(false);
        heapLabel = chip("Heap: -");
        chips.add(chip("PID: " + ProcessHandle.current().pid()));
        chips.add(heapLabel);
        chips.add(chip("Cores: " + Runtime.getRuntime().availableProcessors()));
        chips.add(chip("JVM up: " + formatDuration(ManagementFactory.getRuntimeMXBean().getUptime())));
        stats.add(chips, BorderLayout.EAST);
        return stats;
    }

    private static JPanel section(String title, String hint, JTable table, JPanel actions, JLabel countLabel) {
        JPanel p = app_theme.glassCard();
        p.setLayout(new BorderLayout(0, 6));

        JPanel head = new JPanel(new BorderLayout(8, 0));
        head.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(new Font("Segoe UI", Font.BOLD, 13));
        t.setForeground(app_theme.text());
        t.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_TEXT);
        head.add(t, BorderLayout.WEST);
        head.add(countLabel, BorderLayout.EAST);
        p.add(head, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 4));
        center.setOpaque(false);
        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        center.add(sp, BorderLayout.CENTER);
        center.add(actions, BorderLayout.SOUTH);
        p.add(center, BorderLayout.CENTER);

        JLabel h = new JLabel(hint);
        h.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        h.setForeground(app_theme.muted());
        h.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_MUTED);
        p.add(h, BorderLayout.SOUTH);
        return p;
    }

    private static JPanel row(JComponent... parts) {
        JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        r.setOpaque(false);
        for (JComponent c : parts) r.add(c);
        return r;
    }

    private static JLabel chip(String text) {
        JLabel l = new JLabel(" " + text + " ");
        l.setFont(new Font("Consolas", Font.BOLD, 11));
        l.setForeground(app_theme.text());
        l.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_TEXT);
        l.setOpaque(true);
        l.setBackground(app_theme.withAlpha(app_theme.accent(), 30));
        l.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 999; borderColor: " + app_theme.hex(app_theme.accent()) + ";");
        l.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.innerBorder()),
                BorderFactory.createEmptyBorder(2, 8, 2, 8)));
        return l;
    }

    private static JLabel hint(String s) {
        JLabel l = new JLabel(s);
        l.setFont(new Font("Consolas", Font.PLAIN, 10));
        l.setForeground(app_theme.muted());
        l.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_MUTED);
        return l;
    }

    private static JButton refreshButton() {
        JButton b = app_theme.outlineButton("Refresh");
        b.addActionListener(e -> refresh());
        return b;
    }

    private static JButton interruptThreadButton() {
        JButton b = app_theme.outlineButton("Interrupt Thread");
        b.addActionListener(e -> {
            int r = threadTable.getSelectedRow();
            if (r < 0) return;
            String name = String.valueOf(threadModel.getValueAt(r, 0));
            Thread target = findThread(name);
            if (target == null) return;
            int ok = JOptionPane.showConfirmDialog(main_frame.mainFrameInstance,
                    "Interrupt thread \"" + name + "\"? This can leave a task half-finished.",
                    "Interrupt Thread", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            target.interrupt();
            main_frame.appendToLog("Interrupt sent to thread " + name + ".\n", "warning");
            refresh();
        });
        return b;
    }

    // ===================== process context menu =====================

    private static void installProcessMenu() {
        processMenu = new JPopupMenu();

        JMenuItem endItem = new JMenuItem("End Task");
        endItem.addActionListener(e -> killProcess(menuTargetPid, menuTargetRegistry));
        processMenu.add(endItem);

        JMenuItem restartItem = new JMenuItem("Restart");
        restartItem.addActionListener(e -> restartProcess(menuTargetPid, menuTargetRegistry));
        processMenu.add(restartItem);

        processTable.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON3) {
                    int row = processTable.rowAtPoint(e.getPoint());
                    if (row >= 0) {
                        processTable.setRowSelectionInterval(row, row);
                        Long pidObj = (Long) processModel.getValueAt(row, 0);
                        long pid = pidObj == null ? -1 : pidObj;
                        menuTargetPid = pid;
                        menuTargetRegistry = processRowIds.containsKey(pid) && pid >= 0;
                        restartItem.setVisible(menuTargetRegistry);
                        processMenu.show(processTable, e.getX(), e.getY());
                    }
                }
            }
        });
    }

    private static void killProcess(long pid, boolean registry) {
        ProcessHandle h = ProcessHandle.of(pid).orElse(null);
        if (h == null || !h.isAlive()) {
            main_frame.appendToLog("Process " + pid + " is no longer running.\n", "warning");
            refresh();
            return;
        }
        int ok = JOptionPane.showConfirmDialog(main_frame.mainFrameInstance,
                "End process " + pid + " and all of its child processes?", "End Task",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.YES_OPTION) return;
        h.descendants().forEach(ProcessHandle::destroyForcibly);
        h.destroyForcibly();
        main_frame.appendToLog("Process " + pid + " terminated.\n", "warning");
        refresh();
    }

    private static void restartProcess(long pid, boolean registry) {
        if (!registry) {
            main_frame.appendToLog("Restart is only available for tasks this kit launched itself.\n", "warning");
            return;
        }
        task_registry.Task t = task_registry.restartByPid(pid, line ->
                main_frame.appendToLog(line + "\n", "debug"));
        if (t == null) {
            main_frame.appendToLog("Could not restart process " + pid + " (unknown command).\n", "error");
        } else {
            main_frame.appendToLog("Process restarted as #" + t.id + " (" + t.name + ").\n", "result");
            genesys.tools.utility_tools.play_success_sound();
        }
        refresh();
    }

    private static Thread findThread(String name) {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().equals(name)) return t;
        }
        return null;
    }

    /** Repopulates both tables and the stats chips. Safe to call anytime. */
    public static void refresh() {
        if (!"tasks".equals(main_frame.activeCard())) return;
        SwingUtilities.invokeLater(() -> {
            if (processModel == null) return;

            // ---- stats ----
            Runtime rt = Runtime.getRuntime();
            long used = rt.totalMemory() - rt.freeMemory();
            if (heapLabel != null) {
                heapLabel.setText(String.format(" Heap: %d MB / %d MB ",
                        used / (1024 * 1024), rt.maxMemory() / (1024 * 1024)));
            }

            // ---- processes (all system processes) ----
            processModel.setRowCount(0);
            processRowIds.clear();

            long now = System.currentTimeMillis();
            List<Object[]> rows = new ArrayList<>();

            ProcessHandle.allProcesses()
                    .filter(ProcessHandle::isAlive)
                    .forEach(h -> {
                        long pid = h.pid();
                        var info = h.info();
                        String cmdLine = info.commandLine().orElse(
                                info.command().map(c -> String.join(" ", c)).orElse("?"));
                        String name = shortCommand(cmdLine);
                        String user = info.user().orElse("?");
                        Instant start = info.startInstant().orElse(null);
                        String elapsed = start == null ? "-"
                                : formatDuration(now - start.toEpochMilli());
                        Long cpu = info.totalCpuDuration()
                                .map(java.time.Duration::toMillis).orElse(-1L);
                        String cpuStr = cpu < 0 ? "-" : formatDuration(cpu);

                        boolean registry = task_registry.isRegistryPid(pid);
                        processRowIds.put(pid, registry ? pid : -1L);

                        rows.add(new Object[]{
                                pid, name, "running", elapsed, cpuStr, user, cmdLine
                        });
                    });

            rows.sort(Comparator.comparing(r -> (String) r[1], String.CASE_INSENSITIVE_ORDER));
            for (Object[] r : rows) processModel.addRow(r);

            if (processCountLabel != null) {
                processCountLabel.setText(processModel.getRowCount() + " processes");
            }

            // ---- threads ----
            threadModel.setRowCount(0);
            List<Thread> threads = new ArrayList<>(Thread.getAllStackTraces().keySet());
            threads.sort(Comparator.comparing(Thread::getName, String.CASE_INSENSITIVE_ORDER));
            for (Thread t : threads) {
                threadModel.addRow(new Object[]{
                        t.getName(),
                        t.getState().toString(),
                        t.isDaemon() ? "yes" : "no",
                        t.getPriority()
                });
            }
            if (threadCountLabel != null) {
                threadCountLabel.setText(threads.size() + " threads");
            }

            main_panels_menu.refresh();
        });
    }

    private static String shortCommand(String cmd) {
        if (cmd == null || cmd.isEmpty()) return "?";
        String c = cmd.trim();
        int slash = Math.max(c.lastIndexOf('/'), c.lastIndexOf('\\'));
        if (slash >= 0) c = c.substring(slash + 1);
        int space = c.indexOf(' ');
        if (space >= 0) c = c.substring(0, space);
        if (c.length() > 32) c = c.substring(0, 32);
        return c.isEmpty() ? "?" : c;
    }

    private static String formatDuration(long millis) {
        if (millis < 0) return "-";
        long s = millis / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return String.format("%dh %02dm", h, m);
        if (m > 0) return String.format("%dm %02ds", m, sec);
        return sec + "s";
    }
}
