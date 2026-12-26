import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.function.Function;

/** Optional in-game check for the packaged Fabric 1.21.11 JAR in a disposable game directory. */
final class SmokeWalk {
    private final Object commands;
    private final Class<?> pos;
    private double startZ = Double.NaN, minYaw = 360, maxYaw = -360, minPitch = 90, maxPitch = -90;
    private int samples, phase, lastTick = -1, phaseStart, x, y, z;
    private boolean turning, reversed, lookedDown;
    private int arrived = -1;
    private Object cow;
    private double peakY;
    private boolean started;
    private int reached;
    private boolean pushed;
    private final Object inputs, attack, sneak;
    private final Method forced;
    private boolean down;
    private int strokes, firstOreGone = -1;
    private boolean protectedFeet;
    private int lowestFood = 20;
    private float lowestHealth = 20;
    private float healthAfterFood = -1;

    SmokeWalk(ClassLoader loader, Object client, Object screen, Object commands, Object primary) throws Exception {
        this.commands = commands;
        inputs = call(primary, "getInputOverrideHandler");
        var key = loader.loadClass("baritone.api.utils.input.Input");
        attack = key.getField("CLICK_LEFT").get(null);
        sneak = key.getField("SNEAK").get(null);
        forced = inputs.getClass().getMethod("isInputForcedDown", key);
        pos = loader.loadClass("net.minecraft.class_2338");
        Object config = loader.loadClass("net.minecraft.class_7712").getField("field_40260").get(null);
        Object features = call(config, "comp_1011");
        Object rules = loader.loadClass("net.minecraft.class_1928").getConstructor(features.getClass()).newInstance(features);
        Object survival = loader.loadClass("net.minecraft.class_1934").getField("field_9215").get(null);
        Object peaceful = loader.loadClass("net.minecraft.class_1267").getField("field_5801").get(null);
        Object settings = loader.loadClass("net.minecraft.class_1940").getConstructors()[0]
                .newInstance("SmokeWalk", survival, false, peaceful, true, rules, config);
        Object options = loader.loadClass("net.minecraft.class_5285").getConstructor(long.class, boolean.class, boolean.class)
                .newInstance(42L, false, false);
        Method flat = method(loader.loadClass("net.minecraft.class_5317"), "method_64225");
        Function<Object, Object> dimensions = registries -> {
            try { return flat.invoke(null, registries); }
            catch (Exception ex) { throw new IllegalStateException(ex); }
        };
        Object flows = call(client, "method_41735");
        method(flows.getClass(), "method_41895").invoke(flows, "SmokeWalk", settings, options, dimensions, screen);
    }

    boolean sample(Object client, Object screen, Object overlay) throws Exception {
        if (screen != null || overlay != null) return false;
        Object player = client.getClass().getField("field_1724").get(client);
        if (player == null) return false;
        int tick = player.getClass().getField("field_6012").getInt(player);
        if (tick == lastTick) return false;
        lastTick = tick;
        double currentZ = (double) call(player, "method_23321");
        double yaw = Math.IEEEremainder((float) call(player, "method_36454"), 360);
        double pitch = (float) call(player, "method_36455");
        if (Double.isNaN(startZ)) {
            if (!(boolean) call(player, "method_24828")) return false;
            call(client.getClass().getField("field_1729").get(client), "method_1610");
            startZ = currentZ;
            phaseStart = tick;
            if (Boolean.getBoolean("moderntone.guardOnly")) {
                beginGuard(player, tick);
                return false;
            }
            execute("goto ~ ~ ~32");
            return false;
        }
        if (phase > 2) return fixture(client, player, tick);
        if (tick - phaseStart > 450) throw new IllegalStateException("Timeout in phase " + phase);
        double distance = currentZ - startZ;
        System.out.printf("SMOKE angles phase=%d t=%d d=%.2f yaw=%.4f pitch=%.4f%n", phase, tick, distance, yaw, pitch);
        if (phase == 0) {
            if (distance > 6 && distance < 30) {
                minYaw = Math.min(minYaw, yaw);
                maxYaw = Math.max(maxYaw, yaw);
                minPitch = Math.min(minPitch, pitch);
                maxPitch = Math.max(maxPitch, pitch);
                samples++;
            }
            if (distance < 31.4) return false;
            if (samples < 6 || maxYaw - minYaw < 0.02 || maxPitch - minPitch < 0.02)
                throw new IllegalStateException("Player angles did not vary on a straight path");
            System.out.printf("SMOKE straight d=%.2f samples=%d yaw=[%.3f,%.3f] pitch=[%.3f,%.3f]%n",
                    distance, samples, minYaw, maxYaw, minPitch, maxPitch);
            phase = 1;
            phaseStart = tick;
            execute("goto ~ ~ ~-16");
        } else if (phase == 1) {
            turning |= Math.abs(yaw) > 30 && Math.abs(yaw) < 150;
            reversed |= Math.abs(yaw) > 165;
            if (distance > 16.7) return false;
            if (arrived < 0) arrived = tick;
            if (tick - arrived < 20 || !(boolean) call(player, "method_24828")) return false;
            if (!turning || !reversed) throw new IllegalStateException("Missing intermediate or final turn");
            System.out.println("SMOKE reverse OK");
            x = (int) Math.floor((double) call(player, "method_23317"));
            y = (int) Math.floor((double) call(player, "method_23318")) - 1;
            z = (int) Math.floor(currentZ);
            System.out.printf("SMOKE floor x=%d y=%d z=%d%n", x, y, z);
            if (hole(client)) throw new IllegalStateException("Expected unbroken flat floor");
            phase = 2;
            phaseStart = tick;
            execute("mine grass_block");
        } else {
            lookedDown |= pitch > 15;
            if (!lookedDown || !hole(client)) return false;
            execute("cancel");
            System.out.println("SMOKE mined grass block");
            phase = 3;
            phaseStart = tick;
            send(player, "tp @s 20.5 -60 0.5 0 15", "summon cow 20.5 -60 2.5 {PersistenceRequired:1b}",
                    "attribute @e[type=cow,limit=1,sort=nearest] minecraft:movement_speed base set 0");
        }
        return false;
    }

    private void send(Object player, String... commands) throws Exception {
        Object connection = player.getClass().getField("field_3944").get(player);
        for (String command : commands)
            connection.getClass().getMethod("method_45730", String.class).invoke(connection, command);
    }

    private int count(Object player, String item) throws Exception {
        var loader = player.getClass().getClassLoader();
        var inventory = call(player, "method_31548");
        Object type = loader.loadClass("net.minecraft.class_1802").getField(item).get(null);
        return (int) method(inventory.getClass(), "method_18861").invoke(inventory, type);
    }

    private boolean fixture(Object client, Object player, int tick) throws Exception {
        int elapsed = tick - phaseStart;
        if (phase == 10) return ore(client, player, elapsed, tick);
        if (phase >= 6) return guard(client, player, elapsed, tick);
        if (elapsed < 35) return false;
        if (elapsed > (phase == 5 ? 1650 : 560)) throw new IllegalStateException("Timeout phase " + phase);
        Object world = client.getClass().getField("field_1687").get(client);
        if (phase == 3) {
            if ((boolean) forced.invoke(inputs, sneak)) throw new IllegalStateException("Sneaking while pushing");
            if (!started) {
                Object hit = client.getClass().getField("field_1765").get(client);
                if (hit == null || !hit.getClass().getName().equals("net.minecraft.class_3966")) return false;
                cow = call(hit, "method_17782");
                execute("push 20 -60 7");
                started = true;
            }
            double cx = (double) call(cow, "method_23317"), cz = (double) call(cow, "method_23321");
            if (tick % 10 == 0) System.out.printf("SMOKE push cow %.2f %.2f player %.2f %.2f%n", cx, cz,
                    call(player, "method_23317"), call(player, "method_23321"));
            reached = Math.hypot(cx - 20.5, cz - 7.5) <= 0.5 ? reached + 1 : 0;
            if (reached < 10 && elapsed < 500) return false;
            pushed = reached >= 10;
            System.out.println("SMOKE push " + (pushed ? "OK" : "FAILED"));
            execute("cancel");
            send(player, "tp @s 30.5 -60 0.5 0 20", "give @s diamond_pickaxe", "fill 29 -60 3 31 -60 3 stone",
                    "setblock 30 -60 -2 stone");
            phase = 4;
        } else if (phase == 4) {
            boolean pressed = (boolean) forced.invoke(inputs, attack);
            if (pressed && !down) strokes++;
            down = pressed;
            if (!started) {
                execute("mine 3 stone");
                started = true;
            }
            int items = count(player, "field_20412");
            if (tick % 10 == 0) System.out.printf("SMOKE stone count=%d pitch=%.1f%n", items, call(player,"method_36455"));
            if ((boolean) world.getClass().getMethod("method_22347", pos).invoke(world,
                    pos.getConstructor(int.class,int.class,int.class).newInstance(30,-60,-2)))
                throw new IllegalStateException("Mined behind before clearing front row");
            if (items < 3) return false;
            if (strokes != 1) throw new IllegalStateException("Expected one continuous stroke, saw " + strokes);
            System.out.println("SMOKE front row and pickup OK, one stroke");
            execute("cancel");
            send(player, "tp @s 40.5 -60 0.5 0 12", "give @s diamond_axe",
                    "fill 40 -60 3 41 -53 4 spruce_log", "effect give @s haste 180 3 true");
            phase = 5;
            peakY = -60;
        } else {
            if (!started) {
                execute("mine 32 spruce_log");
                started = true;
            }
            double py = (double) call(player, "method_23318");
            peakY = Math.max(py, peakY);
            int items = count(player, "field_8684");
            if (tick % 20 == 0) System.out.printf("SMOKE tree count=%d xyz=%.2f %.2f %.2f yaw=%.1f pitch=%.1f%n",
                    items, call(player,"method_23317"), py, call(player,"method_23321"),
                    call(player,"method_36454"), call(player,"method_36455"));
            if (items < 32 || py > -59.9 || peakY < -55) return false;
            System.out.println("SMOKE tree returned, collected " + items + " logs");
            execute("cancel");
            if (!pushed) throw new IllegalStateException("Push missed destination");
            System.out.println("SMOKE PASS walk, reverse, mining, push, pickup and tree");
            phase = 10;
            send(player, "tp @s 50.5 -60 0.5 0 15", "setblock 50 -60 3 iron_ore", "setblock 51 -60 3 stone");
        }
        phaseStart = tick;
        started = false;
        return false;
    }

    private boolean ore(Object client, Object player, int elapsed, int tick) throws Exception {
        if (elapsed < 25) return false;
        if (elapsed > 300) throw new IllegalStateException("Skipped late ore in vein");
        if (!started) {
            execute("set mineGoalUpdateInterval 0");
            execute("set allowOnlyExposedOres true");
            execute("set mineScanDroppedItems false");
            execute("mine iron_ore");
            started = true;
        }
        Object world = client.getClass().getField("field_1687").get(client);
        Method empty = world.getClass().getMethod("method_22347", pos);
        var constructor = pos.getConstructor(int.class, int.class, int.class);
        if (!(boolean) empty.invoke(world, constructor.newInstance(50, -60, 3))) return false;
        if (firstOreGone == -1) firstOreGone = tick;
        if (firstOreGone >= 0) {
            if (tick - firstOreGone < 4) return false;
            send(player, "setblock 51 -60 3 iron_ore");
            firstOreGone = Integer.MIN_VALUE;
            return false;
        }
        if (!(boolean) empty.invoke(world, constructor.newInstance(51, -60, 3))) return false;
        System.out.println("SMOKE delayed ore OK, both mined without periodic scan");
        execute("cancel");
        execute("set mineGoalUpdateInterval 5");
        execute("set allowOnlyExposedOres false");
        execute("set mineScanDroppedItems true");
        beginGuard(player, tick);
        return false;
    }

    private void beginGuard(Object player, int tick) throws Exception {
        phase = 6;
        phaseStart = tick;
        started = false;
        send(player, "time set midnight", "difficulty normal", "gamerule minecraft:spawn_mobs false",
                "tp @s 60.5 -60 0.5 0 0", "effect clear @s", "clear @s", "give @s cobblestone 16",
                "summon zombie 60.5 -60 4.5 {PersistenceRequired:1b}");
    }

    private boolean guard(Object client, Object player, int elapsed, int tick) throws Exception {
        double px = (double) call(player, "method_23317"), pz = (double) call(player, "method_23321");
        float hp = (float) call(player, "method_6032");
        int food = (int) call(call(player, "method_7344"), "method_7586");
        if (tick % 10 == 0) System.out.printf("SMOKE guard %d t=%d pos=%.2f %.2f hp=%.1f food=%d%n", phase, elapsed, px,pz,hp,food);
        if (elapsed > 280 || hp <= 0) throw new IllegalStateException("Survival failed phase " + phase);
        if (elapsed < 9) return false;
        if (!started) {
            execute("goto ~ ~ ~25");
            started = true;
        }
        if (phase == 6) {
            if (pz > 1.8) throw new IllegalStateException("Walked toward zombie");
            if (Math.hypot(px - 60.5, pz - 4.5) < 7) return false;
            System.out.println("SMOKE zombie retreat OK");
            execute("cancel");
            send(player, "kill @e[type=zombie]", "tp @s 75.5 -60 0.5 0 0",
                    "fill 77 -60 2 80 -58 2 stone", "summon skeleton 75.5 -60 12.5 {NoAI:1b,PersistenceRequired:1b}");
        } else if (phase == 7) {
            if (pz > 3) throw new IllegalStateException("Walked toward archer");
            if (!(px > 77.5 || Math.hypot(px - 75.5, pz - 12.5) > 16)) return false;
            System.out.println("SMOKE skeleton response OK");
            execute("cancel");
            send(player, "kill @e[type=skeleton]", "tp @s 90.5 -60 0.5 0 18",
                    "summon creeper 90.5 -60 3.5 {ignited:1b,Fuse:45s,PersistenceRequired:1b}");
        } else if (phase == 8) {
            var world = client.getClass().getField("field_1687").get(client);
            var empty = world.getClass().getMethod("method_22347", pos);
            for (int i = 1; i <= 2; i++)
                protectedFeet |= !(boolean) empty.invoke(world, pos.getConstructor(int.class,int.class,int.class).newInstance(90,-60,i));
            if (elapsed < 62) return false;
            if (!protectedFeet || hp < 1) throw new IllegalStateException("No protection from creeper");
            System.out.println("SMOKE creeper foot cover OK, health " + hp);
            execute("cancel");
            send(player, "kill @e[type=creeper]", "tp @s 110.5 -60 0.5 0 0", "give @s bread 8",
                    "damage @s 5 minecraft:generic");
            // Peaceful mode during the earlier tests can leave a full saturation buffer.
            // Set a deterministic starting hunger on the disposable integrated server only.
            Object server = call(client, "method_1576");
            ((java.util.concurrent.Executor) server).execute(() -> {
                try {
                    Object players = call(server, "method_3760");
                    Object testPlayer = players.getClass().getMethod("method_14566", String.class).invoke(players, "SmokeTest");
                    Object data = call(testPlayer, "method_7344");
                    data.getClass().getMethod("method_7581", float.class).invoke(data, 0f);
                    data.getClass().getMethod("method_7580", int.class).invoke(data, 10);
                } catch (Exception ex) { ex.printStackTrace(); }
            });
        } else {
            lowestFood = Math.min(lowestFood, food);
            lowestHealth = Math.min(lowestHealth, hp);
            if (food <= lowestFood || count(player,"field_8229") >= 8) return false;
            if (healthAfterFood < 0) healthAfterFood = hp;
            if (hp <= healthAfterFood) return false;
            System.out.printf("SMOKE food %d to %d, health %.1f to %.1f%n", lowestFood, food, lowestHealth, hp);
            execute("cancel");
            System.out.println("SMOKE PASS survival");
            return true;
        }
        phase++;
        phaseStart = tick;
        started = false;
        return false;
    }

    private boolean hole(Object client) throws Exception {
        Object world = client.getClass().getField("field_1687").get(client);
        Method empty = world.getClass().getMethod("method_22347", pos);
        var constructor = pos.getConstructor(int.class, int.class, int.class);
        for (int i = -5; i <= 5; i++) {
            for (int j = -5; j <= 5; j++) {
                if ((boolean) empty.invoke(world, constructor.newInstance(x + i, y, z + j))) {
                    System.out.printf("SMOKE hole x=%d y=%d z=%d%n", x + i, y, z + j);
                    return true;
                }
            }
        }
        return false;
    }

    private void execute(String command) throws Exception {
        commands.getClass().getMethod("execute", String.class).invoke(commands, command);
    }

    private static Method method(Class<?> type, String name) {
        return Arrays.stream(type.getMethods()).filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
    }

    private static Object call(Object target, String name) throws Exception {
        return target.getClass().getMethod(name).invoke(target);
    }
}
