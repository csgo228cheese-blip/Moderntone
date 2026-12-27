import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.function.Function;

/** Optional in-game check for the packaged Fabric JAR in a disposable game directory. */
final class SmokeWalk {
    private final Object commands,primary;
    private boolean west, east, sent;
    private boolean twoBends;
    private int stalled,longestStop,settledPush,slimeRound,pushRound;
    private double bypassWidth, nearestZombie=100,nearestSlime=100;
    private Object zombie, slime;

    private Object mob(Object client,String type) throws Exception {
        var level=client.getClass().getField("field_1687").get(client);
        for (var entity:(Iterable<?>)call(level,"method_18112"))
            if (entity.getClass().getName().equals(type)) return entity;
        throw new IllegalStateException("Missing active mob "+type);
    }
    private double distance(Object mob,double x,double z) throws Exception {
        return Math.hypot(x-(double)call(mob,"method_23317"),z-(double)call(mob,"method_23321"));
    }
    private double routeLength;
    private double traceX=0.5,traceZ=0.5;
    private int blocksHeld,shieldDamage;
    private int runStart, takeoffs, normalTicks, openTicks,airTicks;
    private boolean onGround;
    private final Class<?> pos;
    private double startZ = Double.NaN, minYaw = 360, maxYaw = -360, minPitch = 90, maxPitch = -90;
    private double prevX, prevZ, prevYaw, prevPitch, maxHeading, maxJitter, maxDrift;
    private int sprintGaps, cruiseTicks;
    private double originX, originZ, routeX, routeZ, crossTrack;
    private boolean measuring;
    private int supportsSeen;
    private int backTaps, sideTaps, pushStrafes;
    private double localTurn, pushTurn, lastPushYaw;
    private final Object backward, leftward, rightward;
    private int moveSamples, jumpSamples;
    private boolean afterPre;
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
        this.primary=primary;
        stepMemory = call(call(primary, "getPathingBehavior"), "stepMemory");
        inputs = call(primary, "getInputOverrideHandler");
        var key = loader.loadClass("baritone.api.utils.input.Input");
        attack = key.getField("CLICK_LEFT").get(null);
        sneak = key.getField("SNEAK").get(null);
        jump = key.getField("JUMP").get(null);
        backward = key.getField("MOVE_BACK").get(null);
        leftward = key.getField("MOVE_LEFT").get(null);
        rightward = key.getField("MOVE_RIGHT").get(null);
        forced = inputs.getClass().getMethod("isInputForcedDown", key);
        pos = loader.loadClass("net.minecraft.class_2338");
        // The render loop can skip several ticks during chunk loading. Record short
        // actions after every client tick, even if a single frame spans the whole stroke.
        var bus = call(primary, "getGameEventHandler");
        var listener = loader.loadClass("baritone.api.event.listener.IGameEventListener");
        var probe = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{listener}, (obj, m, args) -> {
            if (m.getName().equals("onPlayerUpdate"))
                afterPre = call(args[0],"getState").toString().equals("PRE");
            if (m.getName().equals("onPlayerRotationMove") && !Double.isNaN(startZ) && terrainFailure==null) {
                var rotation = call(args[0],"getOriginal");
                if (!afterPre || !call(rotation,"getYaw").equals(call(args[0],"getYaw"))
                        || !call(rotation,"getPitch").equals(call(args[0],"getPitch")))
                    terrainFailure = new IllegalStateException("Inconsistent movement rotation in phase "+phase);
                if (call(args[0],"getType").toString().equals("JUMP")) jumpSamples++;
                else moveSamples++;
            }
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
        if (phase==58 && sent && screen!=null) {
            try (var files=java.nio.file.Files.walk(java.nio.file.Path.of("."),12)) {
                var report=files.filter(f->f.endsWith("moderntone-last-death.txt")).findFirst().orElseThrow();
                var lines=java.nio.file.Files.readAllLines(report);
                if (lines.size()<3 || !lines.getFirst().contains("SmokeTest") || !lines.getLast().contains("HP="))
                    throw new IllegalStateException("Invalid incident report "+lines);
                System.out.println("SMOKE incident history OK lines="+lines.size());
                System.out.println("SMOKE PASS extended");
                return true;
            }
        }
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
            if (Boolean.getBoolean("moderntone.extendedOnly")) {
                phase=Integer.getInteger("moderntone.startPhase",26);
                send(player,"difficulty peaceful","gamerule minecraft:spawn_mobs false","tp @s 0.5 -60 0.5 0 0","clear @s",
                    "fill -7 -60 -2 7 -56 26 air","fill -7 -61 -2 7 -61 26 grass_block");
                if (phase==40) prepareSprint(player);
                if (phase==45) prepareSlime(player);
                if (phase==46) prepareVein(player);
                if (phase==47) prepareShortSteps(player);
                if (phase==49) prepareAccess(player,true);
                if (phase==51) prepareGroup(player);
                if (phase==52) prepareShelf(player);
                if (phase==54) prepareTunnel(player);
                if (phase==55) prepareSources(player);
                if (phase==56) prepareSeal(player);
                if (phase==57) prepareDescent(player);
                if (phase==32) send(player,"give @s diamond_axe","give @s spruce_sapling","fill 0 -60 3 0 -58 3 spruce_log");
                if (phase==36) send(player,"tp @s 0.5 -60 0.5 0 15","summon cow 0.5 -60 2.5 {PersistenceRequired:1b}","attribute @e[type=cow,limit=1,sort=nearest] minecraft:movement_speed base set 0","fill 0 -60 5 0 -58 5 bedrock");
                if (phase==37) {
                    send(player,"item replace entity @s weapon.offhand with cobblestone 12","give @s stone_shovel","fill -1 -63 -3 1 -57 7 bedrock","fill 0 -60 -2 0 -58 6 air","fill 0 -64 2 0 -61 4 air");
                    execute("set allowParkour false");
                }
                if (phase==26) send(player,"fill -6 -60 6 1 -57 6 bedrock","fill -1 -60 13 6 -57 13 bedrock");
                return false;
            }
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
            if (maxPitch>5 || minPitch < -5) throw new IllegalStateException("Gaze pointed at feet on level route");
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
            if (zombie==null) zombie=mob(client,"net.minecraft.class_1642");
            nearestZombie=Math.min(nearestZombie,distance(zombie,px,pz));
            if (hp<19.99 || nearestZombie<1.35 || pz>1.8 && Math.abs(px-60.5)<3.0 && pz<6.5)
                throw new IllegalStateException("Walked toward zombie, minimum clearance="+nearestZombie);
            if (pz<24.8 || Math.abs(px-60.5)>0.75 || distance(zombie,px,pz)<7) return false;
            System.out.printf("SMOKE zombie retreat OK resumed goal minDistance=%.2f hp=%.1f%n",nearestZombie,hp);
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
        if (phase>=26) return extended(client,player,elapsed,tick);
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
            if (Boolean.getBoolean("moderntone.terrainOnly") || Boolean.getBoolean("moderntone.guardOnly")) {
                System.out.println("SMOKE PASS terrain");
                return true;
            }
            prepareSlime(player);
            phase=45;
            phaseStart=tick;
            started=false;
            return false;
        }
        phase++;
        phaseStart = tick;
        started = false;
        return false;
    }

    private void prepareSlime(Object player) throws Exception {
        send(player,"clear @s","tp @s 0.5 -60 0.5 0 0","difficulty normal",
                "fill -10 -60 -4 10 -55 41 air","fill -10 -61 -4 10 -61 41 grass_block",
                "summon slime 0.5 -60 7.5 {Size:1,PersistenceRequired:1b}");
        traceX=traceZ=0.5;
        stalled=longestStop=0;
        nearestSlime=100;
        bypassWidth=0;
        slime=null;
    }

    private void prepareShelf(Object player) throws Exception {
        send(player,"difficulty peaceful","clear @s","kill @e[type=item]","tp @s 0.5 -60 0.5 0 0",
                "fill -3 -60 -3 3 -55 4 air","setblock 1 -58 0 bedrock",
                "summon item 1.5 -57 0.5 {Item:{id:'minecraft:diamond',count:2},Motion:[0.0d,0.0d,0.0d]}");
        airTicks=0;
    }

    private void prepareTunnel(Object player) throws Exception {
        send(player,"difficulty normal","clear @s","give @s diamond_sword","time set midnight",
            "fill -1 -61 -5 1 -58 14 bedrock","fill 0 -60 -5 0 -59 13 air","fill 0 -64 -5 0 -61 -2 air",
            "tp @s 0.5 -60 0.5 0 0");
    }

    private void prepareSeal(Object player) throws Exception {
        send(player,"difficulty normal","clear @s","give @s cobblestone 8","give @s diamond_pickaxe",
                "fill -8 -60 -8 8 -55 25 air","fill -1 -61 -3 5 -58 9 bedrock",
                "fill 0 -60 -2 0 -59 8 air","fill 1 -60 -1 4 -59 -1 stone","tp @s 0.5 -60 0.5 0 0");
    }

    private void prepareDescent(Object player) throws Exception {
        send(player,"difficulty peaceful","clear @s","fill -8 -60 -8 8 -47 25 air",
                "fill -2 -60 -1 2 -55 1 bedrock","fill -2 -60 2 2 -57 3 bedrock",
                "fill -2 -60 4 2 -58 5 bedrock","fill -2 -60 6 2 -60 7 bedrock",
                "tp @s 0.5 -54 0.5 0 0");
        localTurn=0;
    }

    private void prepareSources(Object player) throws Exception {
        send(player,"difficulty peaceful","clear @s","give @s diamond_pickaxe",
            "fill -8 -60 -6 8 -56 26 air","fill -8 -61 -6 8 -61 26 grass_block",
            "setblock 0 -60 4 infested_stone","setblock 0 -59 4 infested_deepslate",
            "setblock 4 -60 10 spawner","setblock 5 -60 11 trial_spawner","setblock 6 -60 12 sculk_shrieker[can_summon=true]",
            "tp @s 0.5 -60 0.5 0 0");
        bypassWidth=0;
    }

    private void prepareGroup(Object player) throws Exception {
        send(player,"time set midnight","difficulty normal","clear @s","tp @s 0.5 -60 0.5 0 0",
                "fill -12 -60 -12 12 -53 25 air","fill -12 -61 -12 12 -61 25 grass_block",
                "fill -2 -60 -3 2 -58 -3 bedrock",
                "summon zombie 2.0 -60 6.5 {PersistenceRequired:1b}",
                "summon zombie -1.0 -60 6.5 {PersistenceRequired:1b}");
    }

    private void prepareAccess(Object player,boolean silk) throws Exception {
        supportsSeen=0;
        send(player,"difficulty peaceful","clear @s","kill @e[type=item]","tp @s 0.5 -60 0.5 0 0",
                "fill -4 -60 -4 4 -49 4 air","fill -4 -61 -4 4 -61 4 grass_block",
                "give @s diamond_pickaxe"+(silk?"[enchantments={silk_touch:1}]":""),
                "give @s iron_ore 2","fill 0 -53 1 1 -53 1 iron_ore");
    }

    private void prepareShortSteps(Object player) throws Exception {
        send(player,"clear @s","kill @e[type=item]","tp @s 0.5 -60 0.5 0 1",
                "summon item 0.5 -60 -1.5 {Item:{id:'minecraft:raw_iron',count:1},Motion:[0.0d,0.0d,0.0d]}");
    }

    private void prepareVein(Object player) throws Exception {
        send(player,"difficulty peaceful","tp @s 0.5 -60 0.5 0 15","clear @s","kill @e[type=item]",
                "give @s diamond_pickaxe","give @s glass 512","fill -2 -60 4 2 -60 4 iron_ore",
                "setblock 2 -60 5 iron_ore","setblock 3 -60 5 iron_ore");
    }

    private void prepareSprint(Object player) throws Exception {
        execute("set sprintJumps false");
        send(player,"tp @s 0.5 -60 0.5 0 0","clear @s","give @s bread 16",
                "effect give @s saturation 1 10 true","gamerule minecraft:spawn_mobs false","difficulty normal","time set noon",
                "fill -2 -60 -2 2 -55 45 air","fill -2 -61 -2 2 -61 45 grass_block");
    }

    private boolean extended(Object client,Object player,int elapsed,int tick) throws Exception {
        if (elapsed<24) return false;
        double px=(double)call(player,"method_23317"),pz=(double)call(player,"method_23321");
        var world=client.getClass().getField("field_1687").get(client);
        float hp=(float)call(player,"method_6032");
        if (tick%30==0) System.out.printf("SMOKE extended phase=%d t=%d x=%.2f z=%.2f hp=%.1f%n",phase,elapsed,px,pz,hp);
        if (elapsed>460) throw new IllegalStateException("Extended timeout "+phase);
        if (!started) {
            switch (phase) {
                case 26 -> { execute("goto 0 -60 21"); execute("why"); }
                case 27 -> execute("depot pack put cobblestone");
                case 28 -> execute("depot pack take cobblestone");
                case 29,30,31 -> {
                    shieldDamage=(int)call(call(player,phase==31?"method_6047":"method_6079"),"method_7919");
                    execute("goto 0 -60 22");
                }
                case 32 -> execute("lumber 3");
                case 33 -> execute("escape");
                case 34,35,36 -> {
                    Object hit=client.getClass().getField("field_1765").get(client);
                    if(hit==null || !hit.getClass().getName().equals("net.minecraft.class_3966")) return false;
                    cow=call(hit,"method_17782");
                    lastPushYaw=(float)call(player,"method_36454");
                    pushStrafes=0;
                    pushTurn=0;
                    execute("push 0 -60 9");
                }
                case 37 -> execute("goto 0 -60 6");
                case 38 -> execute("mine diamond_ore");
                case 39 -> execute("mine stone");
                case 45 -> execute("goto 0 -60 28");
                case 51 -> execute("goto 0 -60 23");
                case 52,53 -> execute("mine diamond_ore 2");
                case 54 -> {
                    send(player,"summon zombie 0.5 -60 5.5 {PersistenceRequired:1b}");
                    execute("goto 0 -60 11");
                }
                case 55,58 -> execute("goto 0 -60 23");
                case 56 -> {
                    send(player,"summon zombie 0.5 -60 5.5 {PersistenceRequired:1b}");
                    execute("goto 4 -60 -1");
                }
                case 57 -> execute("goto 0 -60 13");
                case 49,50 -> {
                    if (count(player,"field_8599")!=2) throw new IllegalStateException("Missing supports");
                    execute("set mineScanDroppedItems true");
                    execute("set mineMaxOreLocationsCount 64");
                    execute("set exploreForBlocks false");
                    execute("mine iron_ore 4");
                }
                case 47 -> {
                    if (Math.hypot(px-0.5,pz-0.5)>0.05) throw new IllegalStateException("Drift after completed task "+px+", "+pz);
                    execute("mine iron_ore 1");
                }
                case 48 -> {
                    if (Math.hypot(px-0.5,pz-0.5)>0.05) throw new IllegalStateException("Drift after pickup "+px+", "+pz);
                    execute("goto -1 -60 0"); // yaw 0 faces +Z, right is -X
                }
                case 46 -> {
                    var inventory = call(player,"method_31548");
                    var getItem = inventory.getClass().getMethod("method_5438",int.class);
                    for (int slot=0;slot<36;slot++) {
                        boolean empty = (boolean)call(getItem.invoke(inventory,slot),"method_7960");
                        if (empty != (slot>=9)) throw new IllegalStateException("Invalid pickup setup in slot "+slot);
                    }
                    execute("set mineGoalUpdateInterval 1");
                    execute("set mineMaxOreLocationsCount 1");
                    execute("set mineScanDroppedItems true");
                    execute("set allowOnlyExposedOres true");
                    execute("mine iron_ore 7");
                }
                case 40,41,42,43,44 -> {
                    onGround=true;
                    airTicks=takeoffs=0;
                    runStart=tick;
                    send(player,"data get entity @s foodExhaustionLevel","data get entity @s foodSaturationLevel");
                    execute("goto 0 -60 40");
                }
            }
            started=true;
            return false;
        }
        switch(phase) {
            case 26 -> {
                if (pz<4 && !twoBends) {
                    Object executor=call(call(primary,"getPathingBehavior"),"getCurrent");
                    if (executor!=null) {
                        var preview=(java.util.List<?>)call(executor,"plannedGroundRoute");
                        if(preview.size()>=3 && (int)call(executor,"plannedThrough")>=21) {
                            twoBends=true;
                            System.out.println("SMOKE route preview "+preview);
                        }
                    }
                }
                routeLength+=Math.hypot(px-traceX,pz-traceZ);
                traceX=px;
                traceZ=pz;
                east |= pz>5.8 && pz<7.2 && px>2.28;
                west |= pz>12.8 && pz<14.2 && px< -1.28;
                if(pz<21) return false;
                if (!twoBends || !east || !west || routeLength>24.5 || empty(world,0,-60,6) || empty(world,0,-60,13)) throw new IllegalStateException("Missed S turns");
                execute("cancel");
                System.out.printf("SMOKE obstacles S-turns OK length=%.3f%n",routeLength);
                send(player,"fill -7 -60 -2 7 -56 26 air","tp @s 0.5 -60 0.5 0 0","give @s shulker_box","give @s diamond_pickaxe",
                        "item replace entity @s inventory.0 with cobblestone 12");
            }
            case 27,28 -> {
                String info=(String)call(primary,"expedition").getClass().getMethod("command",String.class,String[].class)
                        .invoke(call(primary,"expedition"),"depot",new String[]{"pack"});
                if (tick%20==0) System.out.println("SMOKE pack "+info);
                if (!info.contains("Шалкер возвращён") || count(player,"field_20412")!=(phase==27 ? 0 : 12)) return false;
                if (phase==28) {
                    System.out.println("SMOKE shulker put and take OK");
                    send(player,"clear @s","tp @s 0.5 -60 0.5 0 0","time set midnight","difficulty normal",
                            "item replace entity @s weapon.offhand with shield","summon zombie 0.5 -60 3.0 {NoAI:1b,PersistenceRequired:1b}");
                }
            }
            case 29,30,31 -> {
                boolean blocking=(boolean)call(player,"method_6039");
                if(blocking) blocksHeld++;
                if(phase==29 && !sent && blocksHeld>=3) {
                    send(player,"damage @s 5 minecraft:mob_attack by @e[type=zombie,sort=nearest,limit=1]");
                    sent=true;
                }
                if (phase==30 && !sent) {
                    send(player,"summon arrow 0.5 -58.65 12.5 {Motion:[0.0d,0.22d,-1.3d],damage:5.0d}");
                    sent=true;
                }
                if (phase==31 && !sent && blocksHeld>=2) {
                    send(player,"damage @s 8 minecraft:explosion by @e[type=creeper,sort=nearest,limit=1]");
                    sent=true;
                }
                if (hp<19.99) throw new IllegalStateException("Shield failed "+phase+" hp "+hp);
                if (elapsed<43 || !sent || blocksHeld<2) return false;
                int wear=(int)call(call(player,phase==31?"method_6047":"method_6079"),"method_7919")-shieldDamage;
                if(wear<=0) throw new IllegalStateException("No confirmed shield impact "+phase);
                System.out.println("SMOKE shield impact OK phase="+phase+" blocked="+blocksHeld+" wear="+wear);
                execute("cancel");
                if (phase==29) send(player,"kill @e[type=zombie]","tp @s 0.5 -60 0.5 0 0");
                else if(phase==30) send(player,"kill @e[type=arrow]","clear @s","give @s shield","tp @s 0.5 -60 0.5 0 0",
                        "summon creeper 0.5 -60 3.5 {NoAI:1b,PersistenceRequired:1b}");
                else send(player,"difficulty peaceful","clear @s","tp @s 0.5 -60 0.5 0 0","give @s diamond_axe","give @s spruce_sapling",
                        "fill 0 -60 3 0 -58 3 spruce_log");
            }
            case 32 -> {
                if (tick%20==0) System.out.println("SMOKE wood="+count(player,"field_8684")+" air="+empty(world,0,-60,3));
                if (count(player,"field_8684")<3 || empty(world,0,-60,3)) return false;
                if(!empty(world,0,-59,3) || !empty(world,0,-58,3))return false;
                System.out.println("SMOKE lumber OK replanted");
                execute("cancel");
                send(player,"clear @s","tp @s 0.5 -60 0.5 0 0","fill -2 -57 -2 2 -57 2 bedrock");
            }
            case 33 -> {
                if (Math.max(Math.abs(px-0.5),Math.abs(pz-0.5))<2.6) return false;
                System.out.println("SMOKE escape OK");
                execute("cancel");
                send(player,"fill -2 -57 -2 2 -57 2 air","tp @s 0.5 -60 0.5 0 15","summon cow 0.5 -60 2.5 {PersistenceRequired:1b}","attribute @e[type=cow,limit=1,sort=nearest] minecraft:movement_speed base set 0",
                        "fill -1 -60 3 1 -58 3 bedrock","fill -1 -60 2 -1 -58 2 bedrock","fill 1 -60 2 1 -58 2 bedrock");
            }
            case 34 -> {
                if (elapsed<34) return false;
                if ((boolean)call(call(primary,"push"),"isActive") || pz>0.85) throw new IllegalStateException("Push trap");
                System.out.println("SMOKE push inaccessible OK");
                send(player,"fill -1 -60 2 1 -58 3 air","tp @s 0.5 -60 0.5 0 15");
            }
            case 35 -> {
                if (!sent) {
                    if (!(boolean)call(call(primary,"push"),"isActive")) throw new IllegalStateException("No active push");
                    send(player,"tp @e[type=cow,limit=1,sort=nearest] 0.5 -58 2.5");
                    sent=true;
                    phaseStart=tick;
                    return false;
                }
                if ((boolean)call(call(primary,"push"),"isActive")) throw new IllegalStateException("Moving target");
                System.out.println("SMOKE push activity stop OK");
                send(player,"kill @e[type=cow]","tp @s 0.5 -60 0.5 0 15","summon cow 0.5 -60 2.5 {PersistenceRequired:1b}","attribute @e[type=cow,limit=1,sort=nearest] minecraft:movement_speed base set 0","fill 0 -60 5 0 -58 5 bedrock");
            }
            case 36 -> {
                double current=(float)call(player,"method_36454");
                pushTurn+=Math.abs(Math.IEEEremainder(current-lastPushYaw,360));
                lastPushYaw=current;
                if ((boolean)forced.invoke(inputs,leftward) || (boolean)forced.invoke(inputs,rightward)) pushStrafes++;
                double cx=(double)call(cow,"method_23317"),cz=(double)call(cow,"method_23321");
                if(tick%4==0) System.out.printf("SMOKE push obstacle %.3f %.3f player %.3f %.3f%n",cx,cz,px,pz);
                if ((boolean)call(call(primary,"push"),"isActive")) return false;
                if (Math.hypot(cx-0.5,cz-9.5)>0.25) throw new IllegalStateException("Push detour stopped x="+cx+" z="+cz);
                if (++settledPush<10) return false;
                if (pushStrafes==0) throw new IllegalStateException("No lateral input around obstacle");
                System.out.printf("SMOKE push detour OK error=%.3f ticks=%d lateralTicks=%d yawTravel=%.1f%n",
                        Math.hypot(cx-0.5,cz-9.5),elapsed-34,pushStrafes,pushTurn);
                execute("cancel");
                if (++pushRound<3) {
                    send(player,"kill @e[type=cow]","tp @s 0.5 -60 0.5 0 15","summon cow 0.5 -60 2.5 {PersistenceRequired:1b}",
                            "attribute @e[type=cow,limit=1,sort=nearest] minecraft:movement_speed base set 0");
                    settledPush=0;
                    phaseStart=tick;
                    started=false;
                    return false;
                }
                send(player,"kill @e[type=cow]","fill -2 -60 -2 2 -56 9 air","tp @s 0.5 -60 0.5 0 0",
                    "item replace entity @s weapon.offhand with cobblestone 12","give @s stone_shovel","fill -1 -63 -3 1 -57 7 bedrock","fill 0 -60 -2 0 -58 6 air","fill 0 -64 2 0 -61 4 air");
                execute("set allowParkour false");
            }
            case 37 -> {
                if (pz<5.9) return false;
                int left=(int)call(call(player,"method_6079"),"method_7947");
                for(int z=2;z<=4;z++) if(empty(world,0,-61,z) || left>9)
                    throw new IllegalStateException("Offhand bridge missing z="+z+" left="+left);
                execute("cancel");
                System.out.println("SMOKE offhand bridge OK");
                send(player,"clear @s","tp @s 0.5 -60 0.5 0 0","fill -1 -60 -3 1 -57 7 air","fill -1 -63 -3 1 -61 7 grass_block","fill 0 -64 2 0 -64 4 bedrock",
                    "item replace entity @s hotbar.0 with diamond_pickaxe[damage=1556,enchantments={fortune:3}]",
                    "item replace entity @s hotbar.1 with diamond_pickaxe[enchantments={efficiency:5}]","setblock 0 -60 3 diamond_ore");
            }
            case 38,39 -> {
                if (!((boolean)forced.invoke(inputs,attack))) return false;
                {
                    int selected=(int)call(call(player,"method_31548"),"method_67532");
                    if(selected!=phase-38) throw new IllegalStateException("Tool selection "+phase+" slot="+selected);
                    System.out.printf("SMOKE tool selection OK phase=%d slot=%d%n",phase,selected);
                }
                execute("cancel");
                if(phase==38) send(player,"setblock 0 -60 3 stone");
                else prepareSprint(player);
            }
            case 40,41,42,43,44 -> {
                if (phase==44 && px>1.34 && pz>10 && pz<31) sent=true;
                boolean ground=(boolean)call(player,"method_24828");
                if (!ground && onGround) takeoffs++;
                if (!ground) airTicks++;
                onGround=ground;
                if (pz<39.9) return false;
                int duration=tick-runStart;
                int hunger=(int)call(call(player,"method_7344"),"method_7586");
                System.out.printf("SMOKE sprint phase=%d ticks=%d jumps=%d air=%d hunger=%d hp=%.1f%n",
                        phase,duration,takeoffs,airTicks,hunger,hp);
                execute("cancel");
                send(player,"data get entity @s foodExhaustionLevel","data get entity @s foodSaturationLevel");
                if (hp<20 || phase<42 && takeoffs!=0) throw new IllegalStateException("Unsafe or unbudgeted jump");
                if (phase==40) normalTicks=duration;
                if (phase==42) openTicks=duration;
                if (phase>=42 && (takeoffs<3 || duration>=normalTicks))
                    throw new IllegalStateException("No measurable sprint gain "+phase);
                if (phase==43 && openTicks<=duration) throw new IllegalStateException("Low ceiling did not improve time");
                if (phase==44) {
                    if (!sent || takeoffs<10 || duration>=openTicks) throw new IllegalStateException("Unprofitable low detour");
                    prepareSlime(player);
                    phase++;
                    started=sent=false;
                    phaseStart=tick;
                    return false;
                }
                send(player,"tp @s 0.5 -60 0.5 0 0","clear @s","effect give @s saturation 1 10 true");
                if (phase==40) execute("set sprintJumps true");
                if (phase>=41) send(player,"give @s bread 16");
                if (phase==42) send(player,"fill -1 -58 -1 1 -58 44 bedrock");
                if (phase==43) send(player,"fill -1 -58 -1 0 -58 44 air");
            }
            case 45 -> {
                if (slime==null) slime=mob(client,"net.minecraft.class_1621");
                nearestSlime=Math.min(nearestSlime,distance(slime,px,pz));
                if (nearestSlime<1.35) throw new IllegalStateException("Slime body collision "+nearestSlime);
                if (Math.hypot(px-traceX,pz-traceZ)<0.01) stalled++; else stalled=0;
                longestStop=Math.max(longestStop,stalled);
                bypassWidth=Math.max(bypassWidth,Math.abs(px-0.5));
                traceX=px;
                traceZ=pz;
                if (tick%5==0) {
                    System.out.printf("SMOKE pursuit t=%d at=%.2f %.2f slime=%.2f %.2f idle=%d hp=%.1f%n",elapsed,px,pz,
                            call(slime,"method_23317"),call(slime,"method_23321"),stalled,hp);
                    if (stalled>5) execute("why");
                }
                if (hp<19.99 || stalled>17 || elapsed>235) throw new IllegalStateException("Slime pursuit idle="+stalled+" hp="+hp+" elapsed="+elapsed);
                if (pz<27.8 || Math.abs(px-0.5)>0.75) return false;
                if (bypassWidth<2) throw new IllegalStateException("Slime bypass missing");
                System.out.printf("SMOKE slime OK ticks=%d maxStop=%d lateral=%.2f hp=%.1f minDistance=%.2f%n",elapsed-24,longestStop,bypassWidth,hp,nearestSlime);
                execute("cancel");
                if (++slimeRound<3) {
                    send(player,"kill @e[type=slime]");
                    prepareSlime(player);
                    started=false;
                    phaseStart=tick;
                    return false;
                }
                if (moveSamples < 100 || (runStart>0 && jumpSamples<3))
                    throw new IllegalStateException("No movement rotation samples");
                System.out.printf("SMOKE movement view OK motions=%d jumps=%d%n",moveSamples,jumpSamples);
                if (!Boolean.getBoolean("moderntone.extendedOnly")) {
                    System.out.println("SMOKE PASS terrain");
                    return true;
                }
                prepareVein(player);
            }
            case 46 -> {
                int iron=count(player,"field_33400");
                var process=call(primary,"getMineProcess");
                int scans=(int)call(process,"worldScans");
                if (tick%20==0) System.out.printf("SMOKE raw iron=%d scans=%d%n",iron,scans);
                if (iron!=7 || (boolean)call(process,"isActive")) return false;
                for (int x=-2;x<=2;x++) {
                    if (!empty(world,x,-60,4)) throw new IllegalStateException("Unmined row at "+x);
                }
                if (!empty(world,2,-60,5) || !empty(world,3,-60,5))
                    throw new IllegalStateException("Skipped ore around corner");
                if (scans!=0) throw new IllegalStateException("Unnecessary world scans during vein: "+scans);
                System.out.println("SMOKE vein OK raw_iron=7 hotbar=full goals=1 scans="+scans);
                prepareShortSteps(player);
            }
            case 47,48 -> {
                double turn=Math.abs(Math.IEEEremainder((float)call(player,"method_36454"),360));
                localTurn=Math.max(localTurn,turn);
                System.out.printf("SMOKE local phase=%d t=%d x=%.2f z=%.2f yaw=%.2f S=%s D=%s%n",
                        phase,elapsed,px,pz,turn,forced.invoke(inputs,backward),forced.invoke(inputs,rightward));
                if (elapsed>95 || turn>25) throw new IllegalStateException("Excess turn or delay on short step "+phase+" yaw="+turn);
                if (phase==47) {
                    if ((boolean)forced.invoke(inputs,backward)) backTaps++;
                    if (count(player,"field_33400")!=1 || (boolean)call(call(primary,"getMineProcess"),"isActive")) return false;
                    if (backTaps==0 || pz < -1) throw new IllegalStateException("Missed S tap or overran pickup");
                    send(player,"tp @s 0.5 -60 0.5 0 1");
                    break;
                }
                if ((boolean)forced.invoke(inputs,rightward)) sideTaps++;
                if (px>-0.05) return false;
                if (sideTaps==0) throw new IllegalStateException("Missing sidestep");
                System.out.printf("SMOKE short steps OK back=%d right=%d maxYaw=%.2f%n",backTaps,sideTaps,localTurn);
                prepareAccess(player,true);
            }
            case 49,50 -> {
                int stock=count(player,"field_8599");
                int placed=0;
                for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++)
                    for (int y=-60;y<=-59;y++) if (!empty(world,x,y,z)) placed++;
                supportsSeen=Math.max(supportsSeen,placed);
                double y=(double)call(player,"method_23318");
                boolean active=(boolean)call(call(primary,"getMineProcess"),"isActive");
                if (elapsed%20==0) System.out.printf("SMOKE loan phase=%d y=%.2f stock=%d placed=%d active=%s%n",phase,y,stock,placed,active);
                if (phase==49) {
                    if (active || elapsed<50) return false;
                    if (supportsSeen!=2 || placed!=0 || stock!=4 || Math.abs(y+60)>0.01 ||
                            !empty(world,0,-53,1) || !empty(world,1,-53,1))
                        throw new IllegalStateException("Support recovery failed "+supportsSeen+" "+placed+" "+stock+" "+y);
                    System.out.println("SMOKE recovered supports OK");
                    prepareAccess(player,false);
                    break;
                }
                if (supportsSeen!=0 || stock!=2) throw new IllegalStateException("Irreversible placement");
                if (elapsed<110) return false;
                execute("cancel");
                System.out.println("SMOKE irreversible placement rejected OK");
                prepareGroup(player);
            }
            case 51 -> {
                if (hp<19.99 || elapsed>180) throw new IllegalStateException("Group escape failed, health="+hp);
                double nearest=100;
                int mobs=0;
                for (var entity:(Iterable<?>)call(world,"method_18112")) {
                    if (!entity.getClass().getName().equals("net.minecraft.class_1642")) continue;
                    nearest=Math.min(nearest,distance(entity,px,pz));
                    mobs++;
                }
                if (mobs!=2 || nearest<1.6) throw new IllegalStateException("Unsafe group encounter "+mobs+" "+nearest);
                if (Math.abs(px-0.5)<6 || nearest<6) return false;
                System.out.printf("SMOKE group escape OK x=%.2f z=%.2f hp=%.1f%n",px,pz,hp);
                execute("cancel");
                send(player,"kill @e[type=zombie]");
                prepareShelf(player);
            }
            case 52,53 -> {
                double y=(double)call(player,"method_23318");
                if (phase==52 && !(boolean)call(player,"method_24828") && y>-59.2) airTicks++;
                if (phase==52 && elapsed<50) System.out.printf("SMOKE shelf t=%d y=%.3f airborne=%d%n",elapsed,y,airTicks);
                if (elapsed>175) throw new IllegalStateException("Pickup timeout "+phase);
                if (count(player,"field_8477")<2 || (boolean)call(call(primary,"getMineProcess"),"isActive")) return false;
                if (phase==52) {
                    // Item pickup can be acknowledged before the player reaches the apex.
                    if (!(boolean)call(player,"method_24828")) return false;
                    if (airTicks==0 || empty(world,1,-58,0)) throw new IllegalStateException("No shelf jump");
                    System.out.println("SMOKE jump pickup OK");
                    send(player,"clear @s","give @s diamond_pickaxe","fill -1 -60 -1 1 -58 3 bedrock",
                            "fill 0 -60 0 0 -59 2 air","setblock 0 -60 1 stone","tp @s 0.5 -60 0.5 0 0",
                            "summon item 0.5 -60 2.5 {Item:{id:'minecraft:diamond',count:2},Motion:[0.0d,0.0d,0.0d]}");
                    break;
                }
                if (!empty(world,0,-60,1)) throw new IllegalStateException("No access cut");
                System.out.println("SMOKE cut pickup OK");
                prepareTunnel(player);
            }
            case 54 -> {
                if (pz < -0.65 || (double)call(player,"method_23318") < -60.01 || hp<14 || elapsed>250)
                    throw new IllegalStateException("Tunnel defence failed z="+pz+" hp="+hp);
                if (pz<10.8) return false;
                for (var entity:(Iterable<?>)call(world,"method_18112"))
                    if (entity.getClass().getName().equals("net.minecraft.class_1642") && (float)call(entity,"method_6032")>0)
                        throw new IllegalStateException("Left attacker alive");
                System.out.println("SMOKE tunnel defence OK hp="+hp);
                execute("cancel");
                prepareSources(player);
            }
            case 55 -> {
                bypassWidth=Math.max(bypassWidth,0.5-px);
                if (elapsed==50) execute("why");
                if (pz<22.8) return false;
                if (empty(world,0,-60,4) || empty(world,0,-59,4) || bypassWidth<2)
                    throw new IllegalStateException("Missed source detour "+bypassWidth);
                System.out.println("SMOKE spawner detour OK width="+bypassWidth);
                execute("cancel");
                prepareSeal(player);
            }
            case 56 -> {
                if (hp<19.99 || elapsed>260) throw new IllegalStateException("Failed to block pursuer "+hp);
                if (px<3.98) return false;
                if (empty(world,0,-60,1) && empty(world,0,-60,2))
                    throw new IllegalStateException("Missing barrier");
                System.out.println("SMOKE tunnel seal and alternate dig OK");
                execute("cancel");
                prepareDescent(player);
            }
            case 57 -> {
                double turn=Math.abs(Math.IEEEremainder((float)call(player,"method_36454"),360));
                double pitch=Math.abs((float)call(player,"method_36455"));
                localTurn=Math.max(localTurn,turn);
                System.out.printf("SMOKE descent t=%d z=%.2f y=%.2f yaw=%.2f pitch=%.2f%n",elapsed,pz,call(player,"method_23318"),turn,pitch);
                if (turn>50 || pitch>38 || hp<19.99 || elapsed>200)
                    throw new IllegalStateException("Descent tick="+elapsed+" yaw="+turn+" pitch="+pitch+" hp="+hp);
                if (pz<12.8) return false;
                System.out.println("SMOKE stepped descent OK maxYaw="+localTurn);
                execute("cancel");
                send(player,"tp @s 0.5 -60 10.5 0 0");
            }
            case 58 -> {
                if (elapsed>=50 && !sent) {
                    send(player,"kill @s");
                    sent=true;
                }
                return false;
            }
        }
        phase++;
        started=sent=false;
        blocksHeld=0;
        phaseStart=tick;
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
