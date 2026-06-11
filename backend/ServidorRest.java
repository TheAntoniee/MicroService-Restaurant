import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

//  Modelo

class Platillo implements Comparable<Platillo> {
    private static final AtomicInteger contadorId = new AtomicInteger(1);

    public final int    id;
    public final String nombre;
    public final int    prioridad;
    public final String tipo;
    public final long   tiempoExpiracion;

    private static final long TIEMPO_VIDA_MS = 15_000;

    public Platillo(String nombre, int prioridad, String tipo) {
        this.id               = contadorId.getAndIncrement();
        this.nombre           = nombre;
        this.prioridad        = prioridad;
        this.tipo             = tipo;
        this.tiempoExpiracion = System.currentTimeMillis() + TIEMPO_VIDA_MS;
    }

    public boolean estaExpirado() {
        return System.currentTimeMillis() > tiempoExpiracion;
    }

    public String etiquetaPrioridad() {
        return switch (prioridad) {
            case 1  -> "URGENTE";
            case 2  -> "NORMAL";
            default -> "BAJA";
        };
    }

    @Override public int compareTo(Platillo otro) {
        return Integer.compare(this.prioridad, otro.prioridad);
    }

    public String toJson() {
        return String.format(
                "{\"id\":%d,\"nombre\":\"%s\",\"prioridad\":%d,\"etiqueta\":\"%s\",\"tipo\":\"%s\"}",
                id, nombre, prioridad, etiquetaPrioridad(), tipo
        );
    }
}

//  Estadísticas 

class Estadisticas {
    private final AtomicInteger totalProducidos      = new AtomicInteger(0);
    private final AtomicInteger totalConsumidos      = new AtomicInteger(0);
    private final AtomicInteger totalExpirados       = new AtomicInteger(0);
    private final AtomicInteger totalEsperasCocinero = new AtomicInteger(0);
    private final AtomicInteger totalEsperasMesero   = new AtomicInteger(0);
    private final AtomicLong    tiempoTotalEspera    = new AtomicLong(0);

    public void registrarProduccion()        { totalProducidos.incrementAndGet(); }
    public void registrarConsumo()           { totalConsumidos.incrementAndGet(); }
    public void registrarExpirado()          { totalExpirados.incrementAndGet(); }
    public void registrarEsperaCocinero()    { totalEsperasCocinero.incrementAndGet(); }
    public void registrarEsperaMesero()      { totalEsperasMesero.incrementAndGet(); }
    public void agregarTiempoEspera(long ms) { tiempoTotalEspera.addAndGet(ms); }

    public String toJson() {
        long c = totalConsumidos.get();
        return String.format(
                "{\"producidos\":%d,\"consumidos\":%d,\"expirados\":%d," +
                        "\"esperasCocinero\":%d,\"esperasMesero\":%d,\"promedioEsperaMs\":%d}",
                totalProducidos.get(), totalConsumidos.get(), totalExpirados.get(),
                totalEsperasCocinero.get(), totalEsperasMesero.get(),
                c > 0 ? tiempoTotalEspera.get() / c : 0
        );
    }

    public void imprimirReporte() {
        System.out.println("\n======== ESTADISTICAS FINALES ========");
        System.out.printf("  Platillos producidos  : %5d%n", totalProducidos.get());
        System.out.printf("  Platillos consumidos  : %5d%n", totalConsumidos.get());
        System.out.printf("  Platillos expirados   : %5d%n", totalExpirados.get());
        System.out.printf("  Esperas del cocinero  : %5d%n", totalEsperasCocinero.get());
        System.out.printf("  Esperas del mesero    : %5d%n", totalEsperasMesero.get());
        long c = totalConsumidos.get();
        System.out.printf("  Tiempo promedio espera: %5d ms%n",
                c > 0 ? tiempoTotalEspera.get() / c : 0);
        System.out.println("======================================");
    }
}

//  Mostrador 

class Mostrador {

    private final Map<String, BlockingDeque<Platillo>> colas;
    private final List<String>                         tipos;
    private final int                                  capacidadPorCola;

    private final Semaphore              mutex       = new Semaphore(1);
    private final Map<String, Semaphore> espacios    = new HashMap<>();
    private final Map<String, Semaphore> disponibles = new HashMap<>();

    private volatile boolean activo = true;
    private final Estadisticas estadisticas;

    public Mostrador(int capacidadPorCola, Estadisticas estadisticas) {
        this.capacidadPorCola = capacidadPorCola;
        this.estadisticas     = estadisticas;
        this.tipos            = List.of("caliente", "frio", "rapido");
        this.colas            = new LinkedHashMap<>();
        for (String tipo : tipos) {
            colas.put(tipo,       new LinkedBlockingDeque<>());
            espacios.put(tipo,    new Semaphore(capacidadPorCola));
            disponibles.put(tipo, new Semaphore(0));
        }
    }

    public Platillo agregarPlatillo(Platillo platillo) throws InterruptedException {
        if (!activo) return null;

        Semaphore esp = espacios.get(platillo.tipo);
        Semaphore dis = disponibles.get(platillo.tipo);

        long t0 = System.currentTimeMillis();
        if (!esp.tryAcquire(3, TimeUnit.SECONDS)) {
            estadisticas.registrarEsperaCocinero();
            log("Mostrador '%s' lleno. Descartando: %s", platillo.tipo, platillo);
            return null;
        }
        estadisticas.agregarTiempoEspera(System.currentTimeMillis() - t0);

        mutex.acquire();
        try {
            BlockingDeque<Platillo> cola = colas.get(platillo.tipo);
            limpiarExpirados(cola, platillo.tipo);

            List<Platillo> lista = new ArrayList<>(cola);
            lista.add(platillo);
            Collections.sort(lista);
            cola.clear();
            cola.addAll(lista);

            estadisticas.registrarProduccion();
            log("PRODUCE  %s | %s: %d/%d", platillo, platillo.tipo, cola.size(), capacidadPorCola);
        } finally {
            mutex.release();
        }
        dis.release();
        return platillo;
    }

    public Platillo tomarPlatillo(String tipoBuscado) throws InterruptedException {
        if (!activo) return null;

        Semaphore dis = disponibles.get(tipoBuscado);
        Semaphore esp = espacios.get(tipoBuscado);

        long t0 = System.currentTimeMillis();
        if (!dis.tryAcquire(3, TimeUnit.SECONDS)) {
            estadisticas.registrarEsperaMesero();
            log("No hay '%s'. Cola vacia.", tipoBuscado);
            return null;
        }
        estadisticas.agregarTiempoEspera(System.currentTimeMillis() - t0);

        mutex.acquire();
        Platillo platillo = null;
        try {
            BlockingDeque<Platillo> cola = colas.get(tipoBuscado);
            limpiarExpirados(cola, tipoBuscado);
            platillo = cola.pollFirst();
            if (platillo != null) {
                estadisticas.registrarConsumo();
                log("ENTREGA  %s | %s restantes: %d", platillo, tipoBuscado, cola.size());
            }
        } finally {
            mutex.release();
        }
        if (platillo != null) esp.release();
        return platillo;
    }

    private void limpiarExpirados(Deque<Platillo> cola, String tipo) {
        cola.removeIf(p -> {
            if (p.estaExpirado()) {
                estadisticas.registrarExpirado();
                espacios.get(tipo).release();
                return true;
            }
            return false;
        });
    }

    public void cerrar() {
        activo = false;
        for (String tipo : tipos) {
            disponibles.get(tipo).release(20);
            espacios.get(tipo).release(20);
        }
    }

    public String estadoJson() {
        StringBuilder sb = new StringBuilder("{\"colas\":{");
        boolean primero = true;
        for (String tipo : tipos) {
            if (!primero) sb.append(",");
            sb.append(String.format("\"%s\":{\"cantidad\":%d,\"capacidad\":%d}",
                    tipo, colas.get(tipo).size(), capacidadPorCola));
            primero = false;
        }
        sb.append("}}");
        return sb.toString();
    }

    public List<String> getTipos() { return tipos; }
    public boolean estaActivo()    { return activo; }

    private static void log(String fmt, Object... args) {
        Object[] arr = new Object[args.length + 1];
        arr[0] = System.currentTimeMillis();
        System.arraycopy(args, 0, arr, 1, args.length);
        System.out.printf("[%tT] " + fmt + "%n", arr);
    }
}

//  Servidor REST principal 

public class ServidorRest {

    private static final int    PUERTO       = 8080;
    private static final int    MAX_HILOS    = 20;
    private static final int    CAP_POR_COLA = 3;

    public static void main(String[] args) throws Exception {

        Estadisticas   estadisticas = new Estadisticas();
        Mostrador      mostrador    = new Mostrador(CAP_POR_COLA, estadisticas);
        ExecutorService pool        = Executors.newFixedThreadPool(MAX_HILOS);

        HttpServer server = HttpServer.create(new InetSocketAddress(PUERTO), 0);

        // POST /platillos  -> agregar platillo
        // GET  /platillos?tipo=<tipo> -> tomar platillo
        server.createContext("/platillos", exchange -> {
            try {
                if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    Map<String, String> params = parseJson(body);

                    String nombre    = params.getOrDefault("nombre", "Desconocido");
                    int    prioridad = Integer.parseInt(params.getOrDefault("prioridad", "3"));
                    String tipo      = params.getOrDefault("tipo", "rapido");

                    if (!mostrador.getTipos().contains(tipo)) {
                        responder(exchange, 400, "{\"error\":\"Tipo invalido. Use: caliente, frio, rapido\"}");
                        return;
                    }

                    Platillo p        = new Platillo(nombre, prioridad, tipo);
                    Platillo agregado = mostrador.agregarPlatillo(p);

                    if (agregado != null) {
                        responder(exchange, 201, "{\"status\":\"PRODUCIDO\",\"platillo\":" + agregado.toJson() + "}");
                    } else {
                        responder(exchange, 503, "{\"status\":\"DESCARTADO\",\"razon\":\"Mostrador lleno o cerrado\"}");
                    }

                } else if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    String query = exchange.getRequestURI().getQuery();
                    String tipo  = extraerParametro(query, "tipo");

                    if (tipo == null || !mostrador.getTipos().contains(tipo)) {
                        responder(exchange, 400, "{\"error\":\"Parametro 'tipo' requerido: caliente, frio, rapido\"}");
                        return;
                    }

                    Platillo p = mostrador.tomarPlatillo(tipo);
                    if (p != null) {
                        responder(exchange, 200, "{\"status\":\"ENTREGADO\",\"platillo\":" + p.toJson() + "}");
                    } else {
                        responder(exchange, 204, "{\"status\":\"VACIO\",\"tipo\":\"" + tipo + "\"}");
                    }

                } else {
                    responder(exchange, 405, "{\"error\":\"Metodo no permitido\"}");
                }
            } catch (Exception e) {
                responder(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
            }
        });

        // GET /mostrador -> estado actual
        server.createContext("/mostrador", exchange -> {
            if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                responder(exchange, 200, mostrador.estadoJson());
            } else {
                responder(exchange, 405, "{\"error\":\"Metodo no permitido\"}");
            }
        });

        // GET /estadisticas
        server.createContext("/estadisticas", exchange -> {
            if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                responder(exchange, 200, estadisticas.toJson());
            } else {
                responder(exchange, 405, "{\"error\":\"Metodo no permitido\"}");
            }
        });

        // DELETE /restaurante -> cerrar
        server.createContext("/restaurante", exchange -> {
            if ("DELETE".equalsIgnoreCase(exchange.getRequestMethod())) {
                mostrador.cerrar();
                responder(exchange, 200, "{\"status\":\"CERRADO\"}");
            } else {
                responder(exchange, 405, "{\"error\":\"Metodo no permitido\"}");
            }
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            mostrador.cerrar();
            pool.shutdownNow();
            estadisticas.imprimirReporte();
        }));

        server.setExecutor(pool);
        server.start();

        System.out.printf("[%tT] Servidor REST activo en http://0.0.0.0:%d%n",
                System.currentTimeMillis(), PUERTO);
    }

    private static void responder(HttpExchange ex, int codigo, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(codigo, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Map<String, String> parseJson(String json) {
        Map<String, String> map = new HashMap<>();
        json = json.trim().replaceAll("[{}]", "");
        for (String par : json.split(",")) {
            String[] kv = par.split(":", 2);
            if (kv.length == 2) {
                String k = kv[0].trim().replaceAll("\"", "");
                String v = kv[1].trim().replaceAll("\"", "");
                map.put(k, v);
            }
        }
        return map;
    }

    private static String extraerParametro(String query, String clave) {
        if (query == null) return null;
        for (String par : query.split("&")) {
            String[] kv = par.split("=", 2);
            if (kv.length == 2 && kv[0].equals(clave)) return kv[1];
        }
        return null;
    }
}
