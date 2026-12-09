import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 验证 rwmod 路径识别和生产 ZIP 字符集读取入口，不依赖 SAF 或 Android 图形环境。 */
public class AndroidArchiveSmoke {
    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    /**
     * 创建临时归档，通过具名实现打开并读取，最后关闭资源并删除本测试文件。
     *
     * @param args 唯一参数为重建后的 Android 命名 JAR
     * @throws Throwable 类加载、真实实现调用、临时文件操作或断言失败时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidArchiveSmoke named-android.jar");
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var reader = loader.loadClass("com.corrodinggames.rts.gameFramework.utility.RwmodFileReader");
            var lookup = MethodHandles.publicLookup();
            var isRwmod = lookup.findStatic(reader, "isRwmodPath",
                    MethodType.methodType(boolean.class, String.class));
            var privateLookup = MethodHandles.privateLookupIn(reader, MethodHandles.lookup());
            var getRoot = privateLookup.findStatic(reader, "getRwmodPath",
                    MethodType.methodType(String.class, String.class));
            var getPath = privateLookup.findStatic(reader, "getPathInZip",
                    MethodType.methodType(String.class, String.class));
            for (var path : new String[]{"mods/demo.rwmod", "mods/demo.rwmod/units/a.ini",
                    "mods\\demo.rwmod\\units\\a.ini"}) {
                require((boolean) isRwmod.invoke(path), "rwmod accepted: " + path);
            }
            require(!(boolean) isRwmod.invoke("mods/demo.rwmod.txt"), "suffix boundary");
            require("mods/demo.rwmod".equals((String) getRoot.invoke("mods/demo.rwmod/units/a.ini")),
                    "archive path excludes entry");
            require("units/a.ini".equals((String) getPath.invoke("mods\\demo.rwmod\\units\\a.ini")),
                    "entry separators normalized");
            require("".equals((String) getPath.invoke("mods/demo.rwmod")), "archive root entry");
            try {
                getRoot.invoke("mods/demo.zip/file");
                throw new AssertionError("non-rwmod root accepted");
            } catch (RuntimeException expected) {
                require(expected.getMessage().contains("Could not find .rwmod"), "missing archive diagnostic");
            }
            var zipReader = loader.loadClass("com.corrodinggames.rts.gameFramework.utility.ZipFileReader");
            var open = MethodHandles.privateLookupIn(zipReader, MethodHandles.lookup())
                    .findStatic(zipReader, "openZipFileWithCharset",
                            MethodType.methodType(ZipFile.class, String.class, Charset.class));
            var archive = Files.createTempFile("devil-archive-smoke-", ".rwmod");
            var entryName = "units/caf\u00e9.ini";
            var payload = new byte[]{7, 8, 9};
            try {
                try (var output = new ZipOutputStream(Files.newOutputStream(archive), StandardCharsets.ISO_8859_1)) {
                    output.putNextEntry(new ZipEntry(entryName));
                    output.write(payload);
                    output.closeEntry();
                }
                try (var zip = (ZipFile) open.invoke(archive.toString(), StandardCharsets.ISO_8859_1)) {
                    require(1 == zip.size(), "archive entry count");
                    var entry = zip.getEntry(entryName);
                    require(entry != null && payload.length == entry.getSize(), "requested charset decodes entry");
                    try (var input = zip.getInputStream(entry)) {
                        require(Arrays.equals(payload, input.readAllBytes()), "entry content");
                    }
                }
                // 删除后真实打开必须失败，验证异常传播及句柄已关闭。
                Files.delete(archive);
                try {
                    open.invoke(archive.toString(), StandardCharsets.ISO_8859_1);
                    throw new AssertionError("missing archive opened");
                } catch (java.io.IOException expected) {
                    require(expected.getCause() != null, "archive failure retains cause");
                }
            } finally {
                Files.deleteIfExists(archive);
            }
            System.out.println("Verified rwmod path boundaries, entry normalization and charset ZIP read/failure");
        }
    }
}
