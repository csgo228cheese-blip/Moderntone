import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.function.Function;

/** Optional in-game check for the packaged Fabric 1.21.11 JAR in a disposable game directory. */
final class SmokeWalk {
    private final Object look, commands;
    private double startZ = Double.NaN, maxYaw, maxPitch;
    private int samples;

    SmokeWalk(ClassLoader loader, Object client, Object screen, Object primary, Object commands) throws Exception {
        this.commands = commands;
        this.look = call(primary, "getLookBehavior");
        Object config = loader.loadClass("net.minecraft.class_7712").getField("field_40260").get(null);
        Object features = call(config, "comp_1011");
        Object rules = loader.loadClass("net.minecraft.class_1928").getConstructor(features.getClass()).newInstance(features);
        Object survival = loader.loadClass("net.minecraft.class_1934").getField("field_9215").get(null);
        Object peaceful = loader.loadClass("net.minecraft.class_1267").getField("field_5801").get(null);
        Object settings = loader.loadClass("net.minecraft.class_1940").getConstructors()[0]
                .newInstance("SmokeWalk", survival, false, peaceful, false, rules, config);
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
        if (player == null || !(boolean) call(player, "method_24828")) return false;
        double z = (double) call(player, "method_23321");
        if (Double.isNaN(startZ)) {
            startZ = z;
            commands.getClass().getMethod("execute", String.class).invoke(commands, "goto ~ ~ ~32");
            System.out.println("SMOKE walk started Z=" + z);
            return false;
        }
        Object renderer = client.getClass().getField("field_1773").get(client);
        Object camera = call(renderer, "method_19418");
        float partial = (float) call(camera, "method_55437");
        double yaw = Math.abs((float) call(camera, "method_19330") - (float) call(player, "method_36454"));
        double pitch = Math.abs((float) call(camera, "method_19329") - (float) call(player, "method_36455"));
        double distance = z - startZ;
        if (distance > 6 && distance < 30) {
            maxYaw = Math.max(maxYaw, yaw);
            maxPitch = Math.max(maxPitch, pitch);
            samples++;
            System.out.printf("SMOKE walk d=%.2f yaw=%.4f pitch=%.4f offset=%.4f%n", distance, yaw, pitch,
                    look.getClass().getMethod("cameraPitchOffset", float.class).invoke(look, partial));
        }
        if (distance < 31.4) return false;
        if (samples < 4 || !(maxYaw > 0.01 && maxYaw < 1 && maxPitch > 0.01 && maxPitch < 0.6))
            throw new IllegalStateException("Unexpected camera motion " + samples + " " + maxYaw + " " + maxPitch);
        System.out.printf("SMOKE PASS walk distance=%.2f samples=%d maxYaw=%.4f maxPitch=%.4f%n",
                distance, samples, maxYaw, maxPitch);
        return true;
    }

    private static Method method(Class<?> type, String name) {
        return Arrays.stream(type.getMethods()).filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
    }

    private static Object call(Object target, String name) throws Exception {
        return target.getClass().getMethod(name).invoke(target);
    }
}
