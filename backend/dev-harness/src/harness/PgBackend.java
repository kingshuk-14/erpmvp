package harness;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Runs the harness JdbcTemplate's SQL on a REAL PostgreSQL through ONE persistent psql process (one session, so BEGIN / COMMIT /
 * ROLLBACK span calls exactly as a Spring-managed transaction would on one connection). Not a JDBC driver: parameters are inlined
 * as literals by the stub JdbcTemplate. Used by harness.PostgresStoreTest only.
 */
public final class PgBackend implements JdbcTemplate.Backend, AutoCloseable {
    private static final char FS = '\u001f', RS = '\u001e';
    private static final String END = "__AV_END__", ROWS = "__AV_ROWS__ ";
    private final Process proc;
    private final Writer in;
    private final BufferedReader out;
    private final List<String> sqlLog = new ArrayList<>();

    public PgBackend(String database) throws IOException {
        ProcessBuilder pb = new ProcessBuilder("psql", "-q", "-A", "-X", "-F", String.valueOf(FS), "-R", String.valueOf(RS), database);
        pb.redirectErrorStream(true);
        pb.environment().put("PGOPTIONS", "-c timezone=UTC");
        proc = pb.start();
        in = new OutputStreamWriter(proc.getOutputStream(), StandardCharsets.UTF_8);
        out = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
        send("\\pset footer off\n\\pset null '\u0001NULL\u0001'\n\\set VERBOSITY terse\n\\echo " + END + "\n");
        readUntilEnd();
    }

    private void send(String s) throws IOException { in.write(s); in.flush(); }

    private String readUntilEnd() throws IOException {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = out.readLine()) != null) {
            if (line.equals(END)) return sb.toString();
            sb.append(line).append('\n');
        }
        throw new IOException("psql ended unexpectedly: " + sb);
    }

    @Override
    public synchronized JdbcTemplate.Result run(String sql) {
        sqlLog.add(sql);
        try {
            send(sql + ";\n\\echo " + ROWS + ":ROW_COUNT\n\\echo " + END + "\n");
            String text = readUntilEnd();
            int mark = text.lastIndexOf(ROWS);
            if (mark < 0) throw new DataAccessException("No row count from psql: " + text);
            String body = text.substring(0, mark);
            int count = Integer.parseInt(text.substring(mark + ROWS.length()).trim());
            for (String l : body.split("\n")) if (l.startsWith("ERROR:")) throw new DataAccessException(l);
            if (body.isEmpty()) return new JdbcTemplate.Result(List.of(), List.of(), count);
            if (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
            String[] recs = body.split(String.valueOf(RS), -1);
            List<String> cols = Arrays.asList(recs[0].split(String.valueOf(FS), -1));
            List<String[]> rows = new ArrayList<>();
            for (int i = 1; i < recs.length; i++) {
                String[] cells = recs[i].split(String.valueOf(FS), -1);
                for (int c = 0; c < cells.length; c++) if (cells[c].equals("\u0001NULL\u0001")) cells[c] = null;
                rows.add(cells);
            }
            return new JdbcTemplate.Result(cols, rows, count);
        } catch (IOException e) {
            throw new DataAccessException("psql I/O failure: " + e.getMessage());
        }
    }

    // ---- transaction control (what Spring's transaction manager would do on the connection) -------------------------------

    public void begin() { run("BEGIN"); }
    public void commit() { run("COMMIT"); }
    public void rollback() { run("ROLLBACK"); }

    /** Plain statement for set-up / assertions. */
    public List<String[]> rows(String sql) { return run(sql).rows(); }
    public String one(String sql) { List<String[]> r = rows(sql); return r.isEmpty() ? null : r.get(0)[0]; }

    @Override
    public void close() {
        try { send("\\q\n"); } catch (IOException ignored) { }
        proc.destroy();
    }
}
