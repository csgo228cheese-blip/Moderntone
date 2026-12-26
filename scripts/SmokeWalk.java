import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.function.Function;

/** Optional in-game check for the packaged Fabric JAR in a disposable game directory. */
final class SmokeWalk {
    private final Object commands;
    private final Class<?> pos;
    private double startZ = Double.NaN, minYaw = 360, maxYaw = -360, minPitch = 90, maxPitch = -90;
    private double prevX, prevZ, prevYaw, prevPitch, maxHeading, maxJitter, maxDrift;
    private int sprintGaps, cruiseTicks;
    private double originX, originZ, routeX, routeZ, crossTrack;
    private boolean measuring;
    private int samples, phase, lastTick = -1, phaseStart, x, y, z;
    private boolean turning, reversed, lookedDown;
    private int arrived = -1;
    private Object cow;
    private double peakY, descentTravel, lastTreeX, lastTreeZ, lastTreeYaw, descentYaw;
    private int descentSamples;
    private boolean started;
    private int reached;
    private boolean pushed;
    private final Object inputs, attack, sneak;
    private final Method forced;
    private boolean down;
    private int strokes, firstOreGone = -1;
    private boolean protectedFeet;
    private double lastX, lastZ;
    private int oblique, firstCut = -1, lastCut, waterJumps;
    private final Object jump, stepMemory;
    private boolean unblocked;
    private int swims, blocksRaised;
    private boolean usedWater;
    private boolean terrainDone;
    private Exception terrainFailure;
    private int lowestFood = 20;
    private float lowestHealth = 20;
    private float healthAfterFood = -1;

    SmokeWalk(ClassLoader loader, Object client, Object screen, Object commands, Object primary) throws Exception {
        this.commands = commands;
        stepMemory = call(call(primary, "getPathingBehavior"), "stepMemory");
        inputs = call(primary, "getInputOverrideHandler");
        var key = loader.loadClass("baritone.api.utils.input.Input");
        attack = key.getField("CLICK_LEFT").get(null);
        sneak = key.getField("SNEAK").get(null);
        jump = key.getField("JUMP").get(null);
        forced = inputs.getClass().getMethod("isInputForcedDown", key);
        pos = loader.loadClass("net.minecraft.class_2338");
        // The render loop can skip several ticks during chunk loading. Record short
        // actions after every client tick, even if a single frame spans the whole stroke.
        var bus = call(primary, "getGameEventHandler");
        var listener = loader.loadClass("baritone.api.event.listener.IGameEventListener");
        var probe = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{listener}, (obj, m, args) -> {
            if (m.getName().equals("onPostTick") && phase <= 1 && !Double.isNaN(startZ)) {
                try {
                    Object player = client.getClass().getField("field_1724").get(client);
                    if (player != null) measureWalk(player);
                } catch (Exception ex) { terrainFailure = ex; }
            }
            if (m.getName().equals("onPostTick") && phase >= 11 && !terrainDone && terrainFailure == null) {
                try {
                    Object player = client.getClass().getField("field_1724").get(client);
                    if (player != null) {
                        int tick = player.getClass().getField("field_6012").getInt(player);
                        terrainDone = terrain(client, player, tick - phaseStart, tick);
                    }
                } catch (Exception ex) { terrainFailure = ex; }
            }
            return null;
        });
        bus.getClass().getMethod("registerEventListener", listener).invoke(bus, probe);
        Object config = loader.loadClass("net.minecraft.class_7712").getField("field_40260").get(null);
        Object survival = loader.loadClass("net.minecraft.class_1934").getField("field_9215").get(null);
        Object peaceful = loader.loadClass("net.minecraft.class_1267").getField("field_5801").get(null);
        var constructor = loader.loadClass("net.minecraft.class_1940").getConstructors()[0];
        Object settings;
        if (Boolean.getBoolean("moderntone.modern")) {
            var difficulty = loader.loadClass("net.minecraft.world.level.LevelSettings$DifficultySettings")
                    .getConstructor(peaceful.getClass(), boolean.class, boolean.class).newInstance(peaceful, false, false);
            settings = constructor.newInstance("SmokeWalk", survival, difficulty, true, config);
        } else {
            Object features = call(config, "comp_1011");
            Object rules = loader.loadClass("net.minecraft.class_1928").getConstructor(features.getClass()).newInstance(features);
            settings = constructor.newInstance("SmokeWalk", survival, false, peaceful, true, rules, config);
        }
        Object options = loader.loadClass("net.minecraft.class_5285").getConstructor(long.class, boolean.class, boolean.class)
                .newInstance(42L, false, false);
        Class<?> presets = loader.loadClass("net.minecraft.class_5317");
        Function<Object, Object> dimensions = registries -> {
            try {
                if (!Boolean.getBoolean("moderntone.modern")) {
                    return method(presets, "method_64225").invoke(null, registries);
                }
                // The 26.x test preset is a sandstone desert. Select the ordinary grass flat world.
                Class<?> resourceKey = loader.loadClass("net.minecraft.resources.ResourceKey");
                Object registry = loader.loadClass("net.minecraft.core.registries.Registries").getField("WORLD_PRESET").get(null);
                Object lookup = loader.loadClass("net.minecraft.core.HolderLookup$Provider")
                        .getMethod("lookupOrThrow", resourceKey).invoke(registries, registry);
                Object holder = loader.loadClass("net.minecraft.core.HolderGetter").getMethod("getOrThrow", resourceKey)
                        .invoke(lookup, presets.getField("FLAT").get(null));
                return call(call(holder, "value"), "createWorldDimensions");
            }
            catch (Exception ex) { throw new IllegalStateException(ex); }
        };
        Object flows = call(client, "method_41735");
        method(flows.getClass(), "method_41895").invoke(flows, "SmokeWalk", settings, options, dimensions, screen);
    }

    private void measureWalk(Object player) throws Exception {
        double px = (double) call(player, "method_23317"), pz = (double) call(player, "method_23321");
        double yaw = (float) call(player, "method_36454"), pitch = (float) call(player, "method_36455");
        double dx = px - prevX, dz = pz - prevZ;
        if (measuring && Math.hypot(dx, dz) > 0.13) {
            double error = Math.abs(Math.IEEEremainder(yaw - Math.toDegrees(Math.atan2(-dx, dz)), 360));
            maxHeading = Math.max(maxHeading, error);
            boolean straight = phase == 0 && pz - startZ > 5 && pz - startZ < 29;
            boolean oblique = phase == -1 && Math.hypot(px - originX, pz - originZ) > 5
                    && Math.hypot(px - routeX, pz - routeZ) > 3;
            if (oblique) {
                double rx = routeX - originX, rz = routeZ - originZ;
                double errorAcross = ((px - originX) * rz - (pz - originZ) * rx) / Math.hypot(rx, rz);
                crossTrack = Math.max(crossTrack, Math.abs(errorAcross));
            }
            if (straight || oblique) {
                cruiseTicks++;
                if (!(boolean) call(player, "method_5624")) sprintGaps++;
                maxJitter = Math.max(maxJitter, Math.hypot(Math.IEEEremainder(yaw - prevYaw, 360), pitch - prevPitch));
                if (straight) maxDrift = Math.max(maxDrift, Math.abs(dx));
            }
        }
        measuring = true;
        prevX = px; prevZ = pz; prevYaw = yaw; prevPitch = pitch;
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
            if (Boolean.getBoolean("moderntone.terrainOnly")) {
                beginTerrain(player, tick);
                return false;
            }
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
            if (terrainFailure != null) throw terrainFailure;
            System.out.printf("SMOKE cruise ticks=%d sprintGaps=%d headingError=%.2f maxRotation=%.2f lateralStep=%.3f%n",
                    cruiseTicks, sprintGaps, maxHeading, maxJitter, maxDrift);
            if (cruiseTicks < 60 || sprintGaps > 0 || maxHeading > 30 || maxJitter > 3 || maxDrift > 0.05)
                throw new IllegalStateException("Unstable walking or sprint interruption");
            System.out.println("SMOKE reverse OK");
            phase = -1;
            phaseStart = tick;
            arrived = -1;
            originX = (double) call(player, "method_23317");
            originZ = currentZ;
            routeX = Math.floor(originX) + 17.5;
            routeZ = Math.floor(originZ) + 31.5;
            sprintGaps = cruiseTicks = 0;
            maxHeading = maxJitter = 0;
            execute("goto " + (int) Math.floor(routeX) + " " + (int) Math.floor((double) call(player, "method_23318"))
                    + " " + (int) Math.floor(routeZ));
            return false;
        } else if (phase == -1) {
            double remaining = Math.hypot((double) call(player, "method_23317") - routeX, currentZ - routeZ);
            if (remaining > 0.75) return false;
            if (arrived < 0) arrived = tick;
            if (tick - arrived < 20) return false;
            if (terrainFailure != null) throw terrainFailure;
            System.out.printf("SMOKE oblique ticks=%d sprintGaps=%d headingError=%.2f maxRotation=%.2f crossTrack=%.3f%n",
                    cruiseTicks, sprintGaps, maxHeading, maxJitter, crossTrack);
            if (cruiseTicks < 70 || sprintGaps > 0 || maxHeading > 30 || maxJitter > 4 || crossTrack > 0.6)
                throw new IllegalStateException("Unstable oblique route");
            System.out.println("SMOKE PASS routes");
            if (Boolean.getBoolean("moderntone.routesOnly")) return true;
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
        if (phase >= 11) {
            if (terrainFailure != null) throw terrainFailure;
            return terrainDone;
        }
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
            if (tick % 5 == 0) System.out.printf("SMOKE stone count=%d yaw=%.1f pitch=%.1f strokes=%d x=%.2f z=%.2f%n",
                    items, call(player,"method_36454"), call(player,"method_36455"), strokes,
                    call(player, "method_23317"), call(player, "method_23321"));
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
            if (peakY >= -54.1 && py < -54.3 && py > -59.95) {
                double tx = (double) call(player, "method_23317"), tz = (double) call(player, "method_23321");
                double angle = (float) call(player, "method_36454");
                if (descentSamples++ > 0) {
                    descentTravel += Math.hypot(tx - lastTreeX, tz - lastTreeZ);
                    descentYaw += Math.abs(Math.IEEEremainder(angle - lastTreeYaw, 360));
                }
                lastTreeX = tx; lastTreeZ = tz; lastTreeYaw = angle;
            }
            int items = count(player, "field_8684");
            if (tick % 20 == 0) System.out.printf("SMOKE tree count=%d xyz=%.2f %.2f %.2f yaw=%.1f pitch=%.1f%n",
                    items, call(player,"method_23317"), py, call(player,"method_23321"),
                    call(player,"method_36454"), call(player,"method_36455"));
            if (items < 32 || py > -59.9 || peakY < -55) return false;
            System.out.printf("SMOKE descent samples=%d horizontal=%.3f yawTravel=%.2f%n", descentSamples, descentTravel, descentYaw);
            if (descentSamples < 5 || descentTravel > 0.4 || descentYaw > 215)
                throw new IllegalStateException("Repeated walking or spinning during trunk descent");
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
            beginTerrain(player, tick);
            return false;
        }
        phase++;
        phaseStart = tick;
        started = false;
        return false;
    }

    private void checkSpeedMine(Object player, boolean enable) throws Exception {
        if (!Boolean.getBoolean("moderntone.speedMine")) return;
        var loader = player.getClass().getClassLoader();
        Class<?> modules = loader.loadClass("meteordevelopment.meteorclient.systems.modules.Modules");
        Object registry = modules.getMethod("get").invoke(null);
        var type = loader.loadClass("meteordevelopment.meteorclient.systems.modules.player.SpeedMine");
        Object module = modules.getMethod("get", Class.class).invoke(registry, type);
        if (enable && !(boolean) call(module, "isActive")) call(module, "toggle");
        if (!(boolean) call(module, "isActive")) throw new IllegalStateException("Speed Mine inactive");
        System.out.println("SMOKE Speed Mine active " + call(type.getField("mode").get(module), "get"));
    }

    private void beginTerrain(Object player, int tick) throws Exception {
        phase = 11;
        if (Boolean.getBoolean("moderntone.waterOnly")) {
            phase = 20;
            phaseStart = tick;
            send(player, "tp @s 140.5 -60 41.5 0 0");
            return;
        }
        started = false;
        phaseStart = tick;
        send(player, "difficulty peaceful", "clear @s", "fill 9 -61 39 27 -61 48 grass_block", "tp @s 10.5 -60 40.5 0 0");
    }

    private boolean empty(Object world, int x, int y, int z) throws Exception {
        return (boolean) world.getClass().getMethod("method_22347", pos).invoke(world,
                pos.getConstructor(int.class,int.class,int.class).newInstance(x,y,z));
    }

    private boolean terrain(Object client, Object player, int elapsed, int tick) throws Exception {
        if (phase == 20 && elapsed == 10) send(player, "fill 138 -63 39 142 -61 55 bedrock",
                "fill 138 -60 39 138 -60 55 bedrock", "fill 142 -60 39 142 -60 55 bedrock",
                "fill 138 -60 39 142 -60 39 bedrock", "fill 138 -60 55 142 -60 55 bedrock",
                "fill 139 -62 40 141 -60 54 water", "tp @s 140.5 -60 41.5 0 0");
        if (elapsed < 25) return false;
        if (elapsed > 310) throw new IllegalStateException("Timeout terrain " + phase);
        Object world = client.getClass().getField("field_1687").get(client);
        double px = (double) call(player, "method_23317"), pz = (double) call(player, "method_23321");
        double py = (double) call(player, "method_23318");
        if (tick % 20 == 0) System.out.printf("SMOKE terrain %d elapsed=%d pos=%.2f %.2f %.2f cobble=%d%n",
                phase, elapsed, px, py, pz, count(player, "field_20412"));
        if (!started) {
            switch (phase) {
                case 11 -> execute("goto 26 -60 47");
                case 12 -> execute("goto 40 -60 48");
                case 13 -> execute("goto 60 -60 46");
                case 14 -> {
                    checkSpeedMine(player, true);
                    execute("mine stone");
                }
                case 15 -> execute("mine 64 stone");
                case 18 -> execute("mine stone 3 spruce_log 2");
                case 19 -> execute("goto 130 -57 40");
                case 20 -> execute("goto 140 -60 54");
                case 21 -> execute("goto 155 -60 54");
                case 22 -> execute("goto 170 -60 55");
                case 23 -> {
                    execute("sel pos1 185 -60 43");
                    execute("sel pos2 185 -60 43");
                    execute("sel fill cobblestone");
                }
                case 24 -> execute("mine stone 8");
                case 25 -> execute("goto 220 -54 46");
                case 17 -> {
                    call(stepMemory, "clear");
                    execute("goto 110 -60 49");
                }
                case 16 -> {
                    execute("set mineTrash gravel");
                    execute("set autoDiscard true");
                    execute("mine 65 stone");
                }
            }
            started = true;
            lastX = px;
            lastZ = pz;
        }
        if (phase == 20 && tick % 20 == 0) System.out.println("SMOKE swim sprint=" + call(player,"method_5624") + " swimming=" + call(player,"method_5681") + " under=" + call(player,"method_5869"));
        if (phase == 11) {
            double dx = Math.abs(px - lastX), dz = Math.abs(pz - lastZ);
            if (dx > 0.05 && dz / dx > 0.25 && dz / dx < 0.65) oblique++;
            lastX = px;
            lastZ = pz;
            if (Math.hypot(px - 26.5, pz - 47.5) > 0.65) return false;
            if (oblique < 15) throw new IllegalStateException("Grid walk " + oblique);
            System.out.println("SMOKE oblique walk OK samples=" + oblique);
            execute("cancel");
            send(player, "tp @s 40.5 -60 40.5 0 0", "fill 39 -60 39 41 -58 49 bedrock",
                    "fill 40 -59 40 40 -59 48 air", "fill 40 -60 40 40 -60 48 water", "fill 40 -58 40 40 -58 42 air");
        } else if (phase == 12) {
            if ((boolean) forced.invoke(inputs, jump)) waterJumps++;
            if (pz < 48) return false;
            if (waterJumps > 1) throw new IllegalStateException("Jumped in tunnel " + waterJumps);
            System.out.println("SMOKE water tunnel OK jump samples=" + waterJumps);
            execute("cancel");
            send(player, "tp @s 60.5 -60 40.5 0 0", "fill 59 -60 39 61 -57 47 bedrock",
                    "fill 60 -60 40 60 -58 46 air", "setblock 60 -60 43 pointed_dripstone[vertical_direction=up,thickness=tip]");
        } else if (phase == 13) {
            if (empty(world, 60, -60, 43)) throw new IllegalStateException("Broke dripstone");
            if (pz < 46 || py > -59.9) return false;
            System.out.println("SMOKE dripstone jump OK, tip intact");
            execute("cancel");
            send(player, "tp @s 80.5 -60 40.8 0 0", "clear @s",
                    "give @s diamond_pickaxe[enchantments={efficiency:10}]", "give @s dirt 2240",
                    "effect give @s haste 120 1 true", "fill 80 -59 42 80 -59 45 stone");
            down = false;
            strokes = 0;
        } else if (phase == 14) {
            boolean pressed = (boolean) forced.invoke(inputs, attack);
            if (pressed && !down) strokes++;
            down = pressed;
            if (empty(world, 80, -59, 42) && firstCut < 0) firstCut = tick;
            if (!empty(world, 80, -59, 45)) return false;
            if (lastCut == 0) lastCut = tick;
            if (tick - lastCut < 28) return false;
            if (strokes != 1 || firstCut < 0 || lastCut - firstCut > 7 || pz > 41.2 || count(player,"field_20412") != 0)
                throw new IllegalStateException("Full inventory or instant break failed: strokes=" + strokes + " span=" + (lastCut-firstCut) + " z=" + pz);
            System.out.println("SMOKE full inventory and instant mining OK strokes=" + strokes + " span=" + (lastCut-firstCut));
            execute("cancel");
            send(player, "effect clear @s", "item replace entity @s weapon.mainhand with diamond_pickaxe",
                    "kill @e[type=item]", "tp @s 90.5 -60 40.5 0 12",
                    "item replace entity @s inventory.0 with cobblestone 63", "setblock 90 -60 44 stone");
        } else if (phase == 15) {
            if (count(player, "field_20412") != 64) return false;
            System.out.println("SMOKE partial stack OK 63 to 64");
            execute("cancel");
            send(player, "tp @s 100.5 -60 40.5 0 12", "item replace entity @s inventory.1 with gravel 1", "setblock 100 -60 44 stone");
        } else if (phase == 16) {
            if (count(player, "field_20412") != 65) return false;
            execute("cancel");
            execute("set autoDiscard false");
            checkSpeedMine(player, false);
            System.out.println("SMOKE discard OK 64 to 65");
            send(player, "tp @s 110.5 -60 40.5 0 0", "attribute @s minecraft:movement_speed base set 0");
        } else if (phase == 17) {
            if (!unblocked && (int) call(stepMemory, "size") > 0) {
                if (pz > 41.0) throw new IllegalStateException("Expected no progress");
                send(player, "attribute @s minecraft:movement_speed base set 0.1");
                unblocked = true;
            }
            if (!unblocked || pz < 49) return false;
            execute("cancel");
            System.out.println("SMOKE stalled step OK replanned and resumed");
            send(player, "clear @s", "give @s diamond_pickaxe", "give @s diamond_axe", "tp @s 120.5 -60 40.5 0 10",
                    "fill 119 -60 43 121 -60 43 stone", "fill 119 -60 46 120 -60 46 spruce_log");
        } else if (phase == 18) {
            if (count(player, "field_20412") < 3 || count(player, "field_8684") < 2) return false;
            execute("cancel");
            System.out.println("SMOKE mine batch OK 3 stone drops and 2 logs");
            send(player, "clear @s", "give @s cobblestone 16", "tp @s 130.5 -60 40.5 0 20");
        } else if (phase == 19) {
            if ((boolean) forced.invoke(inputs, sneak)) throw new IllegalStateException("Sneaking on pillar");
            if (py < -57.01 || empty(world,130,-58,40) || !(boolean) call(player,"method_24828")) return false;
            System.out.println("SMOKE pillar OK three placements without sneak");
            execute("cancel");
            send(player, "tp @s 140.5 -60 41.5 0 0");
        } else if (phase == 20) {
            if ((boolean) call(player, "method_5681")) swims++;
            if (pz < 53) return false;
            if (swims == 0) throw new IllegalStateException("No swimming pose");
            System.out.println("SMOKE deep swim OK ticks=" + swims);
            execute("cancel");
            send(player, "tp @s 155.5 -60 40.5 0 0", "time set midnight", "difficulty normal",
                    "item replace entity @s weapon.offhand with shield", "summon zombie 155.5 -60 43.5 {NoAI:1b,PersistenceRequired:1b}");
        } else if (phase == 21) {
            if ((boolean) call(player, "method_6039")) blocksRaised++;
            if (blocksRaised < 5) return false;
            execute("cancel");
            System.out.println("SMOKE shield OK player blocking");
            send(player, "kill @e[type=zombie]", "difficulty peaceful", "clear @s", "give @s water_bucket", "tp @s 170.5 -60 40.5 0 0");
        } else if (phase == 22) {
            if (elapsed == 30) send(player, "tp @s 170.5 -46 42.5 0 0");
            if (elapsed <= 30) return false;
            usedWater |= (boolean) call(player, "method_5799");
            if (elapsed < 57 || !usedWater) return false;
            if ((float) call(player, "method_6032") < 20) throw new IllegalStateException("Fall damage");
            System.out.println("SMOKE fall rescue OK water and full health");
            execute("cancel");
            send(player, "clear @s", "give @s cobblestone 16", "tp @s 185.5 -60 40.5 0 10",
                    "fill 184 -60 42 186 -60 44 bedrock", "setblock 185 -60 42 air",
                    "setblock 185 -60 43 water");
        } else if (phase == 23) {
            if (pz > 41.2) throw new IllegalStateException("Unnecessary bridge");
            if (count(player, "field_20412") != 15) return false;
            Object block = world.getClass().getMethod("method_8320", pos).invoke(world,
                    pos.getConstructor(int.class,int.class,int.class).newInstance(185,-60,43));
            if (!block.toString().contains("minecraft:cobblestone")) throw new IllegalStateException("Missed source");
            System.out.println("SMOKE source placement OK from initial position");
            execute("cancel");
            send(player, "clear @s", "tp @s 200.5 -49 40.5 0 10",
                    "fill 188 -59 28 212 -50 52 stone", "fill 195 -49 43 205 -46 48 stone",
                    "give @s diamond_pickaxe[enchantments={efficiency:10}]");
        } else if (phase == 24) {
            if (py < -49.1) throw new IllegalStateException("Dug into a lower layer despite accessible wall");
            if (count(player, "field_20412") < 8) return false;
            execute("cancel");
            System.out.println("SMOKE dense stone OK collected eight at entry elevation");
            send(player, "clear @s", "setblock 220 -55 40 bedrock", "setblock 220 -55 46 bedrock",
                    "tp @s 220.5 -54 40.5 0 16", "give @s cobblestone 16");
        } else {
            if (py < -54.1) throw new IllegalStateException("Fell off bridge");
            if (pz < 46) return false;
            for (int z = 41; z <= 45; z++) if (empty(world, 220,-55,z)) throw new IllegalStateException("Bridge gap");
            System.out.println("SMOKE bridge OK five supported blocks");
            execute("cancel");
            System.out.println("SMOKE PASS terrain");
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
        long start = System.nanoTime();
        commands.getClass().getMethod("execute", String.class).invoke(commands, command);
        if (command.startsWith("mine ")) System.out.printf("SMOKE dispatch %s %.2f ms%n", command, (System.nanoTime() - start) / 1e6);
    }

    private static Method method(Class<?> type, String name) {
        return Arrays.stream(type.getMethods()).filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
    }

    private static Object call(Object target, String name) throws Exception {
        return target.getClass().getMethod(name).invoke(target);
    }
}
