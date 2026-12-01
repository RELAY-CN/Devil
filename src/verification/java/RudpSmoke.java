import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;

/** 在独立类加载器中执行重命名后的协议类，不启动游戏或网络连接。 */
public class RudpSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var segment = loader.loadClass("net.rudp.impl.Segment");
            var parse = Arrays.stream(segment.getDeclaredMethods()).filter(m -> m.getName().equals("parse"))
                    .reduce((a, b) -> { throw new AssertionError("Ambiguous parse"); }).orElseThrow();
            var getBytes = segment.getMethod("getBytes");
            var getType = segment.getMethod("getType");
            String[] tags = {"ACK", "DAT", "EAK", "FIN", "NUL", "RST", "SYN"};
            int[] flags = {0x40, 0x40, 0x60, 0x02, 0x08, 0x10, 0x80};
            for (int index = 0; index < tags.length; index++) {
                var tag = tags[index];
                int length = switch (tag) { case "SYN" -> 22; case "DAT", "EAK" -> 8; default -> 6; };
                var wire = new byte[length];
                wire[0] = (byte) flags[index];
                wire[1] = (byte) (tag.equals("DAT") ? 6 : length);
                wire[2] = 42;
                wire[3] = 17;
                if (tag.equals("SYN")) { wire[4] = 0x10; wire[5] = 1; wire[6] = 1; }
                if (tag.equals("DAT")) { wire[6] = 11; wire[7] = 12; }
                if (tag.equals("EAK")) { wire[4] = 18; wire[5] = 19; }
                var parsed = parse(parse, wire);
                require(parsed.getClass().getName().equals("net.rudp.impl." + tag + "Segment"), tag + " class");
                require(tag.equals(getType.invoke(parsed)), tag + " getType dispatch");
                require(Arrays.equals(wire, (byte[]) getBytes.invoke(parsed)), tag + " roundtrip");
                for (var expected : new Object[][]{{"flags", flags[index]}, {"sequenceNumber", 42},
                        {"headerLength", (int) wire[1]}, {"ackNumber", 17}}) {
                    var field = segment.getDeclaredField((String) expected[0]);
                    field.setAccessible(true);
                    require(field.getInt(parsed) == (int) expected[1], tag + " " + expected[0]);
                }
                segment.getMethod("setAck", int.class).invoke(parsed, 99);
                var acknowledged = (byte[]) getBytes.invoke(parsed);
                require(acknowledged[3] == 99 && (acknowledged[0] & 0x40) != 0, tag + " setAck");
            }
            try {
                parse(parse, new byte[5]);
                throw new AssertionError("Short packet accepted");
            } catch (InvocationTargetException error) {
                require(error.getCause().getMessage().contains("Invalid segment"), "Invalid packet error");
            }
            var profile = loader.loadClass("net.rudp.ReliableSocketProfile");
            Class<?>[] signature = new Class<?>[11];
            Arrays.fill(signature, int.class);
            Object[] values = {16, 17, 300, 18, 5, 4, 3, 2, 1000, 700, 400};
            var configured = profile.getConstructor(signature).newInstance(values);
            String[] names = {"maxSendQueueSize", "maxRecvQueueSize", "maxSegmentSize", "maxOutstandingSegs",
                    "maxRetrans", "maxCumulativeAcks", "maxOutOfSequence", "maxAutoReset", "nullSegmentTimeout",
                    "retransmissionTimeout", "cumulativeAckTimeout"};
            for (int index = 0; index < names.length; index++) {
                var field = profile.getDeclaredField(names[index]);
                field.setAccessible(true);
                require(field.getInt(configured) == (int) values[index], "Profile " + names[index]);
            }
            System.out.println("Verified seven RUDP segment roundtrips, header fields, setAck, invalid input and 11 profile fields: " + args[0]);
        }
    }

    private static Object parse(Method method, byte[] bytes) throws Exception {
        // 兼容编译优化删除恒定 offset 参数后的签名。
        return method.getParameterCount() == 3 ? method.invoke(null, bytes, 0, bytes.length)
                : method.invoke(null, bytes, bytes.length);
    }
}
