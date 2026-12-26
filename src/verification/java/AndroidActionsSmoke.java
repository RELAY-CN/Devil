import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** 在原版命名 JAR 上检查动作编号、界面文本、虚方法分派与按钮闪烁。 */
public class AndroidActionsSmoke {
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void checkButtonEffects(ClassLoader loader, Class<?> action, Object chat) throws Throwable {
        var effect = loader.loadClass("com.corrodinggames.rts.gameFramework.gui.ActionButtonEffect");
        var unit = loader.loadClass("com.corrodinggames.rts.game.units.Unit");
        var lookup = MethodHandles.privateLookupIn(effect, MethodHandles.lookup());
        var add = lookup.findStatic(effect, "addEffect",
                MethodType.methodType(void.class, unit, action, boolean.class, boolean.class));
        var flash = lookup.findStatic(effect, "getFlashValue",
                MethodType.methodType(float.class, unit, action, boolean.class));
        var find = lookup.findStatic(effect, "getEffect", MethodType.methodType(effect, unit, action, boolean.class));
        var tooltip = lookup.findGetter(effect, "inTooltip", boolean.class);
        var tick = lookup.findStatic(effect, "tick", MethodType.methodType(void.class, float.class));

        // 以同一空单位和动作隔离显示位置。两个位置起初使用相同的增减方向。
        Object key = null;
        add.invoke(key, chat, false, false);
        add.invoke(key, chat, false, true);
        require(!(boolean) tooltip.invoke(find.invoke(key, chat, false))
                && (boolean) tooltip.invoke(find.invoke(key, chat, true)), "tooltip cache key");
        add.invoke(key, chat, true, true);
        tick.invoke(5f);
        require((float) flash.invoke(key, chat, false) == 0.5f
                && (float) flash.invoke(key, chat, true) == -0.5f, "independent button effects");
        tick.invoke(5f);
        require(find.invoke(key, chat, false) == null && find.invoke(key, chat, true) == null, "expired effects");
    }

    /**
     * 仅调用不依赖 Android 界面和游戏资源的动作方法。
     *
     * @param args 唯一参数为重映射后的 Android JAR
     * @throws Throwable 类或成员缺失、调用失败或结果不符合预期时抛出
     */
    public static void main(String[] args) throws Throwable {
        require(args.length == 1, "Usage: AndroidActionsSmoke named-android.jar");
        var pkg = "com.corrodinggames.rts.game.units.actions.";
        try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            var action = loader.loadClass(pkg + "Action");
            var id = loader.loadClass(pkg + "ActionId");
            var type = loader.loadClass(pkg + "ActionType");
            var category = loader.loadClass(pkg + "SpecialActionCategory");
            var lookup = MethodHandles.publicLookup();
            var constructor = MethodType.methodType(void.class);
            var chat = lookup.findConstructor(loader.loadClass(pkg + "TeamChatShortcut"), constructor).invoke();
            var ping = lookup.findConstructor(loader.loadClass(pkg + "MapPingShortcut"), constructor).invoke();
            var title = lookup.findVirtual(action, "getDisplayName", MethodType.methodType(String.class));
            var description = lookup.findVirtual(action, "getDescription", MethodType.methodType(String.class));
            require("Team Chat".equals(title.invoke(chat)), "chat title");
            require("Map Ping".equals(title.invoke(ping)), "ping title");
            require("Send a team chat message to your allies".equals(description.invoke(chat)), "chat description");
            require("Send a map ping to your allies".equals(description.invoke(ping)), "ping description");
            var getType = lookup.findVirtual(action, "getActionType", MethodType.methodType(type));
            var getCategory = lookup.findVirtual(action, "getDisplayType", MethodType.methodType(category));
            require(type.getField("infoOnly").get(null) == getType.invoke(chat), "shortcut action type");
            require(category.getField("infoOnly").get(null) == getCategory.invoke(ping), "shortcut display type");

            var flag = MethodType.methodType(boolean.class);
            var info = lookup.findConstructor(loader.loadClass(pkg + "UnitInfoAction"),
                    MethodType.methodType(void.class, boolean.class)).invoke(false);
            var patrol = lookup.findConstructor(loader.loadClass(pkg + "PatrolAction"), constructor).invoke();
            var showInfo = lookup.findVirtual(action, "showInfoOnClick", flag);
            var dim = lookup.findVirtual(action, "useDimmedButtonStyle", flag);
            var skipStatus = lookup.findVirtual(action, "skipActionStatusDisplay", flag);
            var desktopTooltip = lookup.findVirtual(action, "showTooltipOnDesktop", flag);
            require(!(boolean) showInfo.invoke(chat) && (boolean) showInfo.invoke(info), "info click");
            require(!(boolean) dim.invoke(chat) && (boolean) dim.invoke(info), "dimmed button");
            require(!(boolean) skipStatus.invoke(info) && (boolean) skipStatus.invoke(patrol), "action status");
            require(!(boolean) desktopTooltip.invoke(info) && (boolean) desktopTooltip.invoke(patrol),
                    "desktop tooltip");

            var getId = lookup.findVirtual(action, "getActionId", MethodType.methodType(id));
            var matches = lookup.findVirtual(action, "matchesActionId", MethodType.methodType(boolean.class, id));
            var valid = lookup.findStatic(action, "isValidActionId", MethodType.methodType(boolean.class, id));
            var lookupId = lookup.findStatic(id, "getOrCreate", MethodType.methodType(id, String.class));
            // 原版快捷动作基类给已有前缀的参数再加一次前缀。
            var chatId = lookupId.invoke("c__cut_c__cut_chat");
            require(chatId == getId.invoke(chat) && (boolean) matches.invoke(chat, chatId), "interned action id");
            require(!(boolean) matches.invoke(ping, chatId), "different action ids");
            require((boolean) valid.invoke(chatId), "valid action id");
            require(!(boolean) valid.invoke((Object) null), "null id");
            require(!(boolean) valid.invoke(id.getField("EMPTY").get(null)), "empty id");
            var setId = lookup.findVirtual(action, "setActionId", MethodType.methodType(void.class, String.class));
            setId.invoke(ping, "custom");
            require(lookupId.invoke("custom") == getId.invoke(ping), "updated action id");
            checkButtonEffects(loader, action, chat);
            System.out.println("Verified action ids, shortcut text, types, display flags and button effects: " + args[0]);
        }
    }
}
