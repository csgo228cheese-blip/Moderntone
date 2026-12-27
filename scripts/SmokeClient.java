import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

// Outside the game JAR. For 26.x the launcher substitutes the official names before compiling this probe.
public final class SmokeClient {
    private static int ready;
    private static String last = "";
    private static volatile SmokeWalk walk;
    private static boolean done;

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
                            if (done) return;
                            boolean modern = Boolean.getBoolean("moderntone.modern");
                            Object ui = modern ? type.getField("gui").get(client) : client;
                            Object screen = modern ? ui.getClass().getMethod("screen").invoke(ui) : type.getField("field_1755").get(client);
                            Object overlay = ui.getClass().getMethod("method_18506").invoke(ui);
                            String name = screen == null ? "-" : screen.getClass().getName();
                            String state = name + " overlay=" + (overlay == null ? "-" : overlay.getClass().getName());
                            if (!state.equals(last)) System.out.println("SMOKE screen=" + state);
                            last = state;
                            if (walk != null) {
                                if (walk.sample(client, screen, overlay)) {
                                    done = true;
                                    type.getMethod("method_1592").invoke(client);
                                }
                            } else if (screen != null && loader.loadClass("net.minecraft.class_442").isInstance(screen) && overlay == null) {
                                if (++ready == 12) {
                                    if (Boolean.getBoolean("moderntone.baseline")) {
                                        if (loader.getResource("baritone/api/BaritoneAPI.class") != null)
                                            throw new IllegalStateException("Unexpected Baritone class in baseline");
                                        done = true;
                                        System.out.println("SMOKE PASS baseline");
                                        type.getMethod("method_1592").invoke(client);
                                        return;
                                    }
                                    Object provider = loader.loadClass("baritone.api.BaritoneAPI").getMethod("getProvider").invoke(null);
                                    Object primary = provider.getClass().getMethod("getPrimaryBaritone").invoke(provider);
                                    Object mine = primary.getClass().getMethod("getMineProcess").invoke(primary);
                                    Object commands = primary.getClass().getMethod("getCommandManager").invoke(primary);
                                    for (String cmd : new String[]{"mine", "queue", "depot", "memory", "guard", "routeinfo", "push", "farm", "lumber", "escape", "resume", "why"}) {
                                        if (commands.getClass().getMethod("getCommand", String.class).invoke(commands, cmd) == null)
                                            throw new IllegalStateException("Missing command " + cmd);
                                    }
                                    System.out.println("SMOKE PASS title screen, commands, " + mine.getClass().getName());
                                    if (!Boolean.getBoolean("moderntone.walk")) {
                                        Object flight = primary.getClass().getMethod("getElytraProcess").invoke(primary);
                                        System.out.println("SMOKE optional elytra backend loaded=" + flight.getClass().getMethod("isLoaded").invoke(flight));
                                    }
                                    if (Boolean.getBoolean("moderntone.walk")) {
                                        walk = new SmokeWalk(loader, client, screen, commands, primary);
                                    } else {
                                        done = true;
                                        type.getMethod("method_1592").invoke(client);
                                    }
                                }
                            } else ready = 0;
                        } catch (Exception e) {
                            done = true;
                            e.printStackTrace();
                            try { type.getMethod("method_1592").invoke(client); }
                            catch (Exception stopError) { stopError.printStackTrace(); }
                        } finally {
                            pending.set(false);
                        }
                    });
                }
                Thread.sleep(walk == null ? 250 : 35);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
