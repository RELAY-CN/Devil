import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 直接调用原版配置表达式和目录缓存使用的文本方法。 */
public class AndroidStringUtilsSmoke {
    private static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    /**
     * 核对不同解析入口的括号、引号、转义和空项处理。
     *
     * @param args 唯一参数为重建后的 Android 命名 JAR
     * @throws Throwable 缺少命名入口、原版调用失败或结果不符
     */
    public static void main(String[] args) throws Throwable {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: AndroidStringUtilsSmoke named-android.jar");
        }
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var strings = loader.loadClass("com.corrodinggames.rts.gameFramework.utility.StringUtils");
            var lookup = MethodHandles.publicLookup();
            var split = lookup.findStatic(strings, "splitOutsideBrackets",
                    MethodType.methodType(ArrayList.class, String.class, String.class));
            var array = lookup.findStatic(strings, "splitOutsideBracketsToArray",
                    MethodType.methodType(String[].class, String.class, String.class));
            var index = lookup.findStatic(strings, "indexOfOutsideQuotesAndBrackets",
                    MethodType.methodType(int.class, String.class, String.class, int.class));
            var simple = lookup.findStatic(strings, "indexOfOutsideParentheses",
                    MethodType.methodType(int.class, String.class, String.class));
            var first = lookup.findStatic(strings, "indexOfFirstComparisonOutsideParentheses",
                    MethodType.methodType(int.class, String.class, String[].class));
            var join = lookup.findStatic(strings, "joinEscaped", MethodType.methodType(String.class, String[].class));
            var unescape = lookup.findStatic(strings, "splitEscaped", MethodType.methodType(String[].class, String.class));

            var nested = "a::f(b::c,[d::e])::";
            var parts = List.of("a", "f(b::c,[d::e])", "");
            check(parts, split.invoke(nested, "::"));
            check(parts, List.of((String[]) array.invoke(nested, "::")));
            check(List.of("only"), List.of((String[]) array.invoke("only", ".")));
            check(List.of("f(a,b)", "c[d,e]", "f"), split.invoke("f(a,b),c[d,e],f", ","));
            // 两参数查找只跟踪圆括号，带起点的查找还识别方括号和引号。
            check(2, simple.invoke("[a=b]=c", "="));
            check(5, index.invoke("[a=b]=c", "=", 0));
            check(6, simple.invoke("f(a=b)==c", "=="));
            check(3, index.invoke("a.b.c", ".", 2));
            check(-1, index.invoke("f('a,b',\"c,d\")[e,f]", ",", 0));
            var quoted = "'a,b',\"c,d\"";
            check(5, index.invoke(quoted, ",", 0));
            check(-1, index.invoke(quoted, ",", 6));
            // 原版只检查配置解析器使用的前六项。
            var operators = new String[]{"==", "!=", "<=", ">=", "<", ">", "?"};
            check(7, first.invoke("f(x<y) != a==b", operators));
            check(-1, first.invoke("f(x>y)", operators));
            check(3, first.invoke("x?y>z", operators));

            var names = new String[]{"unit,a", "maps\\test", "", "last"};
            var encoded = (String) join.invoke(names);
            check("unit\\,a,maps\\\\test,,last", encoded);
            check(List.of(names), List.of((String[]) unescape.invoke(encoded)));
            check(List.of("a"), List.of((String[]) unescape.invoke("a,")));
            check(List.of(""), List.of((String[]) unescape.invoke("")));
            System.out.println("Verified nested delimiters, operator lookup and escaped directory entries");
        }
    }
}
