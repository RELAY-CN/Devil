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
        require(args.length == 1 || args.length == 2 && args[1].equals("--android-fields"),
                "Usage: RudpSmoke named.jar [--android-fields]");
        // Android 原包已删除这些访问器；显式验证其实际字段接口，缺名仍会失败。
        boolean androidFields = args.length == 2;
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
                require((int) read(segment, parsed, "sequenceNumber", "getSequenceNumber", androidFields) == 42,
                        tag + " sequence");
                require((int) segment.getMethod("getLength").invoke(parsed) == length, tag + " length dispatch");
                int expectedAck = (flags[index] & 0x40) == 0 ? -1 : 17;
                require((int) segment.getMethod("getAck").invoke(parsed) == expectedAck, tag + " optional ACK");
                require((int) read(segment, parsed, "retransmissionCount", "getRetransmissionCount", androidFields) == 0,
                        tag + " initial retries");
                var retries = segment.getDeclaredField("retransmissionCount");
                retries.setAccessible(true);
                if (androidFields) retries.setInt(parsed, 3);
                else segment.getMethod("setRetransmissionCount", int.class).invoke(parsed, 3);
                require((int) read(segment, parsed, "retransmissionCount", "getRetransmissionCount", androidFields) == 3,
                        tag + " retries");
                require(retries.getInt(parsed) == 3, tag + " retry field");
                require(Arrays.equals(wire, (byte[]) getBytes.invoke(parsed)), tag + " retries stay off wire");
                if (tag.equals("DAT") || tag.equals("EAK")) {
                    String fieldName = tag.equals("DAT") ? "data" : "ackedSequences";
                    String getter = tag.equals("DAT") ? "getData" : "getAckedSequences";
                    var payload = read(parsed.getClass(), parsed, fieldName, getter, androidFields);
                    var field = parsed.getClass().getDeclaredField(fieldName);
                    field.setAccessible(true);
                    require(field.get(parsed) == payload, tag + " payload field");
                    require(tag.equals("DAT") ? Arrays.equals(new byte[]{11, 12}, (byte[]) payload)
                            : Arrays.equals(new int[]{18, 19}, (int[]) payload), tag + " payload");
                }
                for (var expected : new Object[][]{{"flags", flags[index]}, {"sequenceNumber", 42},
                        {"headerLength", (int) wire[1]}, {"ackNumber", 17}}) {
                    var field = segment.getDeclaredField((String) expected[0]);
                    field.setAccessible(true);
                    require(field.getInt(parsed) == (int) expected[1], tag + " " + expected[0]);
                }
                segment.getMethod("setAck", int.class).invoke(parsed, 99);
                var acknowledged = (byte[]) getBytes.invoke(parsed);
                require(acknowledged[3] == 99 && (acknowledged[0] & 0x40) != 0, tag + " setAck");
                require((int) segment.getMethod("getAck").invoke(parsed) == 99, tag + " updated ACK");
            }
            try {
                parse(parse, new byte[5]);
                throw new AssertionError("Short packet accepted");
            } catch (InvocationTargetException error) {
                require(error.getCause().getMessage().contains("Invalid segment"), "Invalid packet error");
            }
            var profile = loader.loadClass("net.rudp.ReliableSocketProfile");
            var defaultProfile = profile.getDeclaredField("defaultProfile").get(null);
            require(profile.isInstance(defaultProfile), "Default profile instance");
            // 各版本默认协议参数不同，静态默认配置应与该版本无参构造一致。
            require(profile.getConstructor().newInstance().toString().equals(defaultProfile.toString()),
                    "Default profile matches default constructor");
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
                if (index >= 2) {
                    String getter = "get" + Character.toUpperCase(names[index].charAt(0)) + names[index].substring(1);
                    require(values[index].equals(read(profile, configured, names[index], getter, androidFields)),
                            "Profile " + getter);
                }
            }
            // 构造端与解析端使用不同断言，避免对称的字段错位仅靠往返检查漏过。
            var syn = loader.loadClass("net.rudp.impl.SYNSegment");
            Class<?>[] synSignature = new Class<?>[10];
            Arrays.fill(synSignature, int.class);
            var handshake = syn.getConstructor(synSignature).newInstance(42, 18, 300, 700, 400, 1000, 5, 4, 3, 2);
            byte[] expectedSyn = {(byte) 0x80, 22, 42, (byte) 0xff, 0x10, 18, 1, 0,
                    1, 44, 2, (byte) 188, 1, (byte) 144, 3, (byte) 232, 5, 4, 3, 2, 0, 0};
            require(Arrays.equals(expectedSyn, (byte[]) getBytes.invoke(handshake)), "SYN constructor wire layout");
            var receivedSyn = expectedSyn.clone();
            // 选项与版本取不同值，防止 protocolVersion 和 optionFlags 对调仍通过。
            receivedSyn[6] = 7;
            var decoded = parse(parse, receivedSyn);
            var protocolVersion = syn.getDeclaredField("protocolVersion");
            protocolVersion.setAccessible(true);
            require(protocolVersion.getInt(decoded) == 1, "SYN protocol version");
            var optionFlags = syn.getDeclaredField("optionFlags");
            optionFlags.setAccessible(true);
            require(optionFlags.getInt(decoded) == 7, "SYN option flags at byte 6");
            for (int index = 2; index < names.length; index++) {
                String getter = "get" + Character.toUpperCase(names[index].charAt(0)) + names[index].substring(1);
                var field = syn.getDeclaredField(names[index]);
                field.setAccessible(true);
                require(field.getInt(decoded) == (int) values[index], "SYN " + names[index]);
                require(values[index].equals(read(syn, decoded, names[index], getter, androidFields)), "SYN " + getter);
            }
            var invalidVersion = expectedSyn.clone();
            invalidVersion[4] = 0x20;
            try {
                parse(parse, invalidVersion);
                throw new AssertionError("Invalid protocol version accepted");
            } catch (InvocationTargetException error) {
                require(error.getCause().getMessage().contains("Invalid RUDP version"), "SYN version validation");
            }
            var dat = loader.loadClass("net.rudp.impl.DATSegment");
            byte[] source = {1, 2, 3, 4};
            var packet = dat.getConstructor(int.class, int.class, byte[].class, int.class, int.class)
                    .newInstance(42, 17, source, 1, 2);
            source[1] = 99;
            require(Arrays.equals(new byte[]{2, 3}, (byte[]) read(dat, packet, "data", "getData", androidFields)),
                    "DAT slice copy");
            var eak = loader.loadClass("net.rudp.impl.EAKSegment");
            var acknowledgments = eak.getConstructor(int.class, int.class, int[].class)
                    .newInstance(42, 17, new int[]{128, 254});
            var decodedEak = parse(parse, (byte[]) getBytes.invoke(acknowledgments));
            require(Arrays.equals(new int[]{128, 254},
                    (int[]) read(eak, decodedEak, "ackedSequences", "getAckedSequences", androidFields)),
                    "EAK unsigned sequences");
            System.out.println("Verified seven RUDP segments, accessors, retransmission state, DAT/EAK payloads, "
                    + "profile fields/getters and SYN wire parameters/version validation ("
                    + (androidFields ? "Android fields" : "desktop accessors") + "): " + args[0]);
        }
    }

    private static Object read(Class<?> type, Object instance, String fieldName, String getter, boolean androidFields)
            throws Exception {
        if (!androidFields) return type.getMethod(getter).invoke(instance);
        require(Arrays.stream(type.getMethods()).noneMatch(method -> method.getName().equals(getter)),
                "Android accessor unexpectedly present: " + getter);
        var field = type.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(instance);
    }

    private static Object parse(Method method, byte[] bytes) throws Exception {
        // 兼容编译优化删除恒定 offset 参数后的签名。
        return method.getParameterCount() == 3 ? method.invoke(null, bytes, 0, bytes.length)
                : method.invoke(null, bytes, bytes.length);
    }
}
