import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** 验证原版资源集合的缩放、扣除、锁定与动态价格的位掩码。 */
public class AndroidResourceAmountsSmoke {
    private static void check(double expected, double actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    /**
     * 在隔离类加载器内执行资源运算。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 无法访问具名声明、原版调用失败或断言不成立
     */
    public static void main(String[] args) throws Throwable {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: AndroidResourceAmountsSmoke named-android.jar");
        }
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var prefix = "com.corrodinggames.rts.game.units.custom.resources.";
            var stored = loader.loadClass(prefix + "StoredResources");
            var resource = loader.loadClass(prefix + "CustomResource");
            var lookup = MethodHandles.publicLookup();
            var scale = lookup.findStatic(stored, "scaledCopy", MethodType.methodType(stored, stored, double.class));
            var subtractRange = lookup.findVirtual(stored, "subtractAllWithinRange",
                    MethodType.methodType(void.class, stored, double.class, double.class));
            var subtract = lookup.findVirtual(stored, "subtractAll", MethodType.methodType(void.class, stored));
            var get = lookup.findVirtual(stored, "getAmount", MethodType.methodType(double.class, resource));
            var set = lookup.findVirtual(stored, "setAmount", MethodType.methodType(void.class, resource, double.class));
            var source = lookup.findConstructor(stored, MethodType.methodType(void.class)).invoke();
            // 集合按引用比较资源。用同一个空键隔离运算，避免初始化依赖 Android Context 的内置资源。
            Object key = null;
            set.invoke(source, key, 2.5);
            var copyFrom = lookup.findVirtual(stored, "copyFrom", MethodType.methodType(void.class, stored));
            var setTo = lookup.findVirtual(stored, "setTo", MethodType.methodType(void.class, stored));
            var copied = lookup.findConstructor(stored, MethodType.methodType(void.class)).invoke();
            set.invoke(copied, key, 8.0);
            copyFrom.invoke(copied, source);
            check(2.5, (double) get.invoke(copied, key));
            set.invoke(copied, key, 8.0);
            check(2.5, (double) get.invoke(source, key));
            var restored = lookup.findConstructor(stored, MethodType.methodType(void.class)).invoke();
            set.invoke(restored, key, 9.0);
            setTo.invoke(restored, source);
            check(2.5, (double) get.invoke(restored, key));
            set.invoke(restored, key, 9.0);
            check(2.5, (double) get.invoke(source, key));
            var resourceLookup = MethodHandles.privateLookupIn(stored, MethodHandles.lookup());
            var addPriceAmount = resourceLookup.findVirtual(stored, "addPriceAmount",
                    MethodType.methodType(void.class, resource, double.class));
            var priceAmount = lookup.findConstructor(stored, MethodType.methodType(void.class)).invoke();
            set.invoke(priceAmount, key, 2.5);
            addPriceAmount.invoke(priceAmount, key, 1.25);
            addPriceAmount.invoke(priceAmount, key, -0.5);
            addPriceAmount.invoke(priceAmount, key, 0.0);
            check(3.25, (double) get.invoke(priceAmount, key));
            var newPriceAmount = lookup.findConstructor(stored, MethodType.methodType(void.class)).invoke();
            addPriceAmount.invoke(newPriceAmount, key, 0.0);
            if (!(boolean) lookup.findVirtual(stored, "isEmpty", MethodType.methodType(boolean.class))
                    .invoke(newPriceAmount)) {
                throw new AssertionError("Zero price amount created a stored resource");
            }
            addPriceAmount.invoke(newPriceAmount, key, 3.0);
            check(3.0, (double) get.invoke(newPriceAmount, key));
            var empty = lookup.findStaticGetter(stored, "EMPTY", stored).invoke();
            try {
                addPriceAmount.invoke(empty, key, 1.0);
                throw new AssertionError("Locked resources accepted a price amount");
            } catch (RuntimeException expected) {
                if (!"StoredResources are locked".equals(expected.getMessage())) {
                    throw expected;
                }
            }
            check(0.0, (double) get.invoke(empty, key));
            var copy = scale.invoke(source, 1.5);
            check(3.75, (double) get.invoke(copy, key));
            subtractRange.invoke(copy, source, 0.0, 2.0);
            subtractRange.invoke(copy, source, 3.0, 4.0);
            check(3.75, (double) get.invoke(copy, key));
            subtractRange.invoke(copy, source, 2.5, 2.5);
            check(1.25, (double) get.invoke(copy, key));
            subtract.invoke(copy, source);
            check(-1.25, (double) get.invoke(copy, key));
            check(2.5, (double) get.invoke(source, key));
            try {
                subtract.invoke(empty, source);
                throw new AssertionError("Locked resources accepted subtraction");
            } catch (RuntimeException expected) {
                if (!"StoredResources are locked".equals(expected.getMessage())) {
                    throw expected;
                }
            }
            check(0.0, (double) get.invoke(empty, key));
            var price = loader.loadClass("com.corrodinggames.rts.game.units.custom.price.DynamicResourcePrice");
            var priceLookup = MethodHandles.privateLookupIn(price, MethodHandles.lookup());
            var bitsType = MethodType.methodType(boolean.class, int.class, int.class);
            var allBits = priceLookup.findStatic(price, "containsAllBits", bitsType);
            var anyBits = priceLookup.findStatic(price, "containsAnyBits", bitsType);
            // 零掩码与符号位能区分全部位检查和任一位检查。
            if (!(boolean) allBits.invoke(0, 0) || (boolean) anyBits.invoke(-1, 0)) {
                throw new AssertionError("Incorrect empty mask semantics");
            }
            for (int bit = 0; bit < Integer.SIZE; bit++) {
                int mask = 1 << bit;
                if (!(boolean) allBits.invoke(-1, mask) || !(boolean) anyBits.invoke(mask, mask)
                        || (boolean) allBits.invoke(~mask, mask) || (boolean) anyBits.invoke(~mask, mask)
                        || (boolean) allBits.invoke(mask, -1) || !(boolean) anyBits.invoke(mask, -1)) {
                    throw new AssertionError("Incorrect flag mask at bit " + bit);
                }
            }
            System.out.println("Verified resource copies, price amounts, subtraction bounds, locked writes and 32-bit price masks");
        }
    }
}
