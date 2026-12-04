package HenryJayZ.CelSuite.Cellium.priv;

// Privileged shell for Shizuku UserService. Keep it tiny: one command runner.
interface IPrivShell {
    String run(String cmd);
    int uid();
}
