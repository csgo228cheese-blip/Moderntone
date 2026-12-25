import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

// Outside the game JAR. Uses Fabric intermediary names for the 1.21.11 client only.
public final class SmokeClient {
    private static int ready;
    private static String last = "";

    public static void main(String[] args) throws Exception {
        Thread render = Thread.currentThread();
        Thread.ofPlatform().daemon().name("Moderntone startup check").start(() -> observe(render));
        Class.forName("net.fabricmc.loader.impl.launch.knot.KnotClient")
                .getMethod("main", String[].class).invoke(null, (Object) args);
    }

    private static void observe(Thread render) {
        try {
            // Wait for the game loop before touching Minecraft or triggering any class loading.
            while (java.util.Arrays.stream(render.getStackTrace()).noneMatch(frame ->
                    frame.getClassName().equals("net.minecraft.class_310") && frame.getMethodName().equals("method_1514"))) {
                Thread.sleep(250);
            }
            ClassLoader loader = render.getContextClassLoader();
            Class<?> type = loader.loadClass("net.minecraft.class_310");
            Object client = type.getMethod("method_1551").invoke(null);
            AtomicBoolean pending = new AtomicBoolean();
            while (render.isAlive()) {
                if (pending.compareAndSet(false, true)) {
                    ((Executor) client).execute(() -> {
                        try {
                            Object screen = type.getField("field_1755").get(client);
                            Object overlay = type.getMethod("method_18506").invoke(client);
                            String name = screen == null ? "-" : screen.getClass().getName();
                            String state = name + " overlay=" + (overlay == null ? "-" : overlay.getClass().getName());
                            if (!state.equals(last)) System.out.println("SMOKE screen=" + state);
                            last = state;
                            if (screen != null && loader.loadClass("net.minecraft.class_442").isInstance(screen) && overlay == null) {
                                if (++ready == 12) {
                                    Object provider = loader.loadClass("baritone.api.BaritoneAPI").getMethod("getProvider").invoke(null);
                                    Object primary = provider.getClass().getMethod("getPrimaryBaritone").invoke(provider);
                                    Object mine = primary.getClass().getMethod("getMineProcess").invoke(primary);
                                    Object commands = primary.getClass().getMethod("getCommandManager").invoke(primary);
                                    for (String cmd : new String[]{"mine", "queue", "depot", "memory", "guard", "routeinfo"}) {
                                        if (commands.getClass().getMethod("getCommand", String.class).invoke(commands, cmd) == null)
                                            throw new IllegalStateException("Missing command " + cmd);
                                    }
                                    System.out.println("SMOKE PASS title screen, commands, " + mine.getClass().getName());
                                    type.getMethod("method_1592").invoke(client);
                                }
                            } else ready = 0;
                        } catch (Exception e) {
                            throw new IllegalStateException("SMOKE probe failed", e);
                        } finally {
                            pending.set(false);
                        }
                    });
                }
                Thread.sleep(250);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
