package cn.bugflow.task.snapshot;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** 只读查询工作副本的版本控制状态（SVN / Git），路径统一为相对工作副本、以 / 分隔。 */
final class VcsStatus {

    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    final String type;
    private final Set<String> dirty = new HashSet<>();
    private final Set<String> ignored = new HashSet<>();

    private VcsStatus(String type) {
        this.type = type;
    }

    static String key(String rel) {
        return WINDOWS ? rel.toLowerCase(Locale.ROOT) : rel;
    }

    boolean tracked() {
        return !"NONE".equals(type);
    }

    /** 该路径（或其上级目录）存在未提交改动 */
    boolean isDirty(String rel) {
        return containsSelfOrParent(dirty, rel);
    }

    boolean isIgnored(String rel) {
        return containsSelfOrParent(ignored, rel);
    }

    boolean isIgnoredSelf(String rel) {
        return ignored.contains(key(rel));
    }

    private static boolean containsSelfOrParent(Set<String> set, String rel) {
        if (set.isEmpty()) {
            return false;
        }
        String k = key(rel);
        while (true) {
            if (set.contains(k)) {
                return true;
            }
            int i = k.lastIndexOf('/');
            if (i < 0) {
                return false;
            }
            k = k.substring(0, i);
        }
    }

    static String detect(Path workspace) {
        for (Path p = workspace; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve(".git"))) {
                return "GIT";
            }
            if (Files.isDirectory(p.resolve(".svn"))) {
                return "SVN";
            }
        }
        return "NONE";
    }

    static VcsStatus read(Path workspace) throws IOException {
        VcsStatus status = new VcsStatus(detect(workspace));
        if ("GIT".equals(status.type)) {
            status.readGit(workspace);
        } else if ("SVN".equals(status.type)) {
            status.readSvn(workspace);
        }
        return status;
    }

    private void readGit(Path workspace) throws IOException {
        String prefix = new String(exec(workspace, "git", "rev-parse", "--show-prefix"), StandardCharsets.UTF_8).trim();
        String out = new String(exec(workspace, "git", "--no-optional-locks", "status", "--porcelain=v1", "-z",
                "--untracked-files=all", "--ignored=matching", "--no-renames", "--", "."), StandardCharsets.UTF_8);
        for (String entry : out.split("\0")) {
            if (entry.length() < 4) {
                continue;
            }
            String path = entry.substring(3);
            if (!path.startsWith(prefix)) {
                continue;
            }
            path = path.substring(prefix.length());
            if (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            if (path.isEmpty()) {
                continue;
            }
            (entry.startsWith("!!") ? ignored : dirty).add(key(path));
        }
    }

    private void readSvn(Path workspace) throws IOException {
        byte[] xml = exec(workspace, "svn", "status", "--xml", "--no-ignore", "--non-interactive");
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            NodeList entries = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml))
                    .getElementsByTagName("entry");
            for (int i = 0; i < entries.getLength(); i++) {
                Element entry = (Element) entries.item(i);
                NodeList wc = entry.getElementsByTagName("wc-status");
                if (wc.getLength() == 0) {
                    continue;
                }
                String item = ((Element) wc.item(0)).getAttribute("item");
                String path = entry.getAttribute("path").replace('\\', '/');
                if (path.startsWith("./")) {
                    path = path.substring(2);
                }
                if (path.isEmpty() || ".".equals(path)) {
                    continue;
                }
                switch (item) {
                    case "ignored" -> ignored.add(key(path));
                    case "modified", "added", "deleted", "replaced", "missing", "unversioned",
                         "conflicted", "obstructed" -> dirty.add(key(path));
                    default -> { }
                }
            }
        } catch (Exception e) {
            throw new IOException("解析 svn status 失败：" + e.getMessage(), e);
        }
    }

    private static byte[] exec(Path dir, String... cmd) throws IOException {
        List<String> command = new ArrayList<>(List.of(cmd));
        Process process = new ProcessBuilder(command)
                .directory(dir.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        process.getOutputStream().close();
        CompletableFuture<byte[]> output = CompletableFuture.supplyAsync(() -> {
            try {
                return process.getInputStream().readAllBytes();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException(cmd[0] + " 命令超时");
            }
            if (process.exitValue() != 0) {
                throw new IOException(String.join(" ", cmd) + " 执行失败，退出码 " + process.exitValue());
            }
            return output.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException(cmd[0] + " 命令被中断", e);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(cmd[0] + " 输出读取失败", e);
        }
    }
}
