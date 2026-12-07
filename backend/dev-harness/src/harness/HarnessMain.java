package harness;

import java.nio.file.Path;

/** Starts the harness server with demo data for browser end-to-end runs: HarnessMain <mainClasses> <frontendDist> <port>. */
public final class HarnessMain {
    public static void main(String[] a) throws Exception {
        MiniContext ctx = HarnessApp.build(Path.of(a[0]), HarnessApp.props(true));
        HarnessServer s = new HarnessServer(ctx, Path.of(a[1]).toAbsolutePath().normalize());
        int port = s.start(Integer.parseInt(a[2]));
        System.out.println("HARNESS READY http://127.0.0.1:" + port + " routes=" + s.routeCount());
        Thread.currentThread().join();
    }
}
