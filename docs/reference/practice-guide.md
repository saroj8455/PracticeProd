# 200 Real-World Prod & Dev Problems — Senior Java Full Stack Practice Guide

Dec 20, 2026 · @ABD

## How to practise these 200 problems

Each problem here is something that actually breaks in Java + Spring Boot + Angular systems. Don’t just read them: build the broken version, measure it, fix it, measure again. That before/after number is what makes your interview answer believable.

### Format of every problem

- **Env:** where you usually meet it, Prod or Dev
- **Symptom:** what you see first (alert, log line, slow page, crash)
- **Root cause:** why it really happens
- **Fix:** what to change, with a code or config snippet
- **Verify:** how you prove it’s fixed (metric, test, log)
- **Practice:** how to recreate it in a small project

### Practice setup (build once, reuse for all 200)

1. **One base project:** Spring Boot 3 + Java 21, Spring Web, Data JPA, Actuator, Validation, Postgres, Redis, Kafka. Add one Angular app for the frontend problems.
2. **docker-compose.yml** with Postgres, Redis, Kafka, Prometheus and Grafana, so every problem runs locally the same way.
3. **One branch per problem:** `p061-n-plus-one-broken` → commit the bug → `p061-fixed` → commit the fix. Your GitHub then shows 200 real fixes, which is a strong portfolio.
4. **Seed data:** a script that inserts 100k–1M rows. Most DB and memory problems only show up with real volume.
5. **Measure with:** k6 or JMeter for load, VisualVM or JDK Mission Control for memory and threads, `EXPLAIN ANALYZE` for SQL, Actuator + Grafana for latency and errors, Chrome DevTools for Angular.

### How to tell each one in an interview (60–90 seconds)

1. What users saw (“checkout API p95 went from 300 ms to 4 s”)
2. How you found the cause (“Grafana showed DB time, SQL logs showed 101 queries per request”)
3. What you changed (“JOIN FETCH + DTO projection”)
4. The result with a number (“down to 2 queries, p95 280 ms”)
5. What you did so it can’t come back (“added a test that counts queries”)

Track your progress in the practice sheet that goes with this doc.

## 1. Java Code Optimization (P001–P020)

### P001 · CSV export builds strings with + in a loop (Prod · Easy)

**Symptom:** Exporting 200k rows takes 40+ seconds and CPU hits 100%. **Root cause:** `csv = csv + line` creates a new String every iteration, copying everything again: O(n²).

```java
StringBuilder sb = new StringBuilder(rows.size() * 80); // pre-size
for (Row r : rows) sb.append(r.id()).append(',').append(r.name()).append('\n');
return sb.toString();
```

**Verify:** export time drops to \~1 s; time it with JMH or a simple stopwatch. **Practice:** an endpoint exporting 200k seeded rows, both versions.

### P002 · Exceptions used for normal flow (Prod · Medium)

**Symptom:** A bulk import API is slow and the logs are flooded. **Root cause:** `Integer.parseInt` inside try/catch for every field; a few million exceptions each build a stack trace, which is expensive.

```java
private static boolean isNumeric(String s) {
    return s != null && !s.isEmpty() && s.chars().allMatch(Character::isDigit);
}
int qty = isNumeric(raw) ? Integer.parseInt(raw) : 0;
```

**Verify:** profiler (async-profiler/JFR) no longer shows `fillInStackTrace` as a hotspot. **Practice:** import 1M rows where 30% are invalid.

### P003 · Autoboxing in a hot loop (Prod · Medium)

**Symptom:** A reporting job has heavy GC and runs slowly. **Root cause:** `Long total = 0L; total += x;` creates a new Long object on every iteration.

```java
long total = 0;                                   // primitive
for (Txn t : txns) total += t.amountPaise();
// or: txns.stream().mapToLong(Txn::amountPaise).sum();
```

**Verify:** JFR allocation profile shows `java.lang.Long` allocations gone. **Practice:** sum 50M numbers both ways and compare time and GC count.

### P004 · Regex compiled on every call (Prod · Easy)

**Symptom:** Email validation is a top CPU method under load. **Root cause:** `str.matches(regex)` compiles the Pattern each time.

```java
private static final Pattern EMAIL = Pattern.compile("^[\\w.+-]+@[\\w-]+\\.[\\w.]+$");
boolean valid = EMAIL.matcher(input).matches();
```

**Verify:** CPU flame graph no longer shows `Pattern.compile`. **Practice:** load test a validation endpoint at 500 rps.

### P005 · List.contains inside a loop: O(n²) (Prod · Easy)

**Symptom:** Matching 50k uploaded IDs against 50k DB IDs takes minutes. **Root cause:** `existingIds.contains(id)` scans the whole list every time.

```java
Set<Long> existing = new HashSet<>(existingIds);       // O(1) lookups
List<Long> newOnes = uploaded.stream().filter(id -> !existing.contains(id)).toList();
```

**Verify:** minutes → milliseconds. **Practice:** reconcile two lists of 100k IDs.

### P006 · Same list streamed many times for dashboard counts (Dev · Easy)

**Symptom:** Dashboard API slow with large lists. **Root cause:** five separate `stream().filter(...).count()` calls, one per status.

```java
Map<Status, Long> counts = orders.stream()
    .collect(Collectors.groupingBy(Order::status, () -> new EnumMap<>(Status.class), Collectors.counting()));
```

**Verify:** one pass instead of five. Better still, do the GROUP BY in SQL. **Practice:** compare both approaches on 1M orders.

### P007 · Debug logging costs CPU even when disabled (Prod · Easy)

**Symptom:** CPU high, but log level is INFO. **Root cause:** `log.debug("Order: " + order)` still builds the string and calls a heavy `toString()`.

```java
log.debug("Order created id={} total={}", order.getId(), order.getTotal()); // lazy formatting
log.atDebug().log(() -> "Full order: " + expensiveDump(order));             // lazy supplier (SLF4J 2)
```

**Verify:** profiler no longer shows `toString` from logging. **Practice:** add a toString that serializes JSON, call it in a hot path.

### P008 · BigDecimal totals don’t match (Prod · Medium)

**Symptom:** Invoice totals off by paise; `equals` says 10.0 ≠ 10.00. **Root cause:** `new BigDecimal(0.1)` takes the inexact double, and `equals` compares scale too.

```java
BigDecimal price = new BigDecimal("0.10");            // or BigDecimal.valueOf(0.1)
BigDecimal total = price.multiply(qty).setScale(2, RoundingMode.HALF_UP);
boolean same = a.compareTo(b) == 0;                     // not equals()
```

**Verify:** unit tests with known invoice values. **Practice:** write a failing test with doubles, then fix it.

### P009 · Money stored as double (Prod · Medium)

**Symptom:** 0.1 + 0.2 = 0.30000000000000004 in a payment summary. **Root cause:** binary floating point can’t represent most decimals.

```java
// Store as long paise (or BigDecimal / NUMERIC(19,2) in DB)
long amountPaise = 1999;                 // ₹19.99
String shown = BigDecimal.valueOf(amountPaise, 2).toPlainString();
```

**Verify:** reconciliation report matches the bank file. **Practice:** sum 1M random amounts as double vs long.

### P010 · Wrong date for Indian users near midnight (Prod · Medium)

**Symptom:** Orders placed at 1 a.m. IST show yesterday’s date. **Root cause:** server runs in UTC and code uses `LocalDate.now()`.

```java
Instant createdAt = Instant.now();                                    // store UTC
LocalDate userDate = createdAt.atZone(ZoneId.of("Asia/Kolkata")).toLocalDate(); // convert for display
```

**Verify:** test with a fixed `Clock` at 19:30 UTC. **Practice:** inject `Clock` into the service and write the test.

### P011 · Duplicates in a HashSet / cache never hits (Dev · Easy)

**Symptom:** Same customer appears twice; cache hit rate is 0%. **Root cause:** key class overrides `equals` but not `hashCode` (or neither).

```java
public record CustomerKey(String tenantId, String customerId) {} // equals + hashCode generated
```

**Verify:** a set test with two equal keys has size 1. **Practice:** break it with a plain class, then switch to a record.

### P012 · Map entry “disappears” after update (Dev · Medium)

**Symptom:** `map.get(key)` returns null though the entry exists. **Root cause:** a mutable field used in `hashCode` was changed after the key was inserted.

```java
// Keys must be immutable
public record SessionKey(String userId, String device) {}
```

**Verify:** test that mutates the old key and shows the lookup failing. **Practice:** reproduce with a mutable key class.

### P013 · Integer IDs compared with == (Prod · Easy)

**Symptom:** Permission check works in testing, fails for IDs above 127 in prod. **Root cause:** Integer cache covers -128..127, so `==` compares references.

```java
if (Objects.equals(order.getUserId(), currentUserId)) { ... }
```

**Verify:** test with ID 1000. **Practice:** write the test first, watch it fail.

### P014 · UnsupportedOperationException on add() (Dev · Easy)

**Symptom:** Crash when adding to a list returned by a helper. **Root cause:** `Arrays.asList`, `List.of` or `stream().toList()` returns a fixed-size or immutable list.

```java
List<String> roles = new ArrayList<>(List.of("USER"));
roles.add("ADMIN");
```

**Verify:** unit test. **Practice:** change `.collect(toList())` to `.toList()` in a project and see what breaks.

### P015 · orElse() makes a DB call every time (Prod · Medium)

**Symptom:** A cache lookup still hits the DB on every request. **Root cause:** `cache.get(id).orElse(repo.load(id))`: the argument of orElse always runs.

```java
Product p = cache.get(id).orElseGet(() -> repo.load(id));
```

**Verify:** SQL log shows no query on a cache hit. **Practice:** count DB calls in a test with Mockito `verify(repo, never())`.

### P016 · StackOverflowError building a category tree (Prod · Medium)

**Symptom:** Menu API crashes for one tenant with very deep categories. **Root cause:** recursive traversal with depth in the thousands (or a cycle in the data).

```java
Deque<Category> stack = new ArrayDeque<>(List.of(root));
Set<Long> seen = new HashSet<>();
while (!stack.isEmpty()) {
    Category c = stack.pop();
    if (!seen.add(c.getId())) continue;   // cycle guard
    process(c);
    c.getChildren().forEach(stack::push);
}
```

**Verify:** test with depth 100k and with a cycle. **Practice:** generate a deep tree and call both versions.

### P017 · Giant if-else for payment types (Dev · Medium · Strategy pattern)

**Symptom:** Every new payment method means editing a 300-line method; bugs leak into other types. **Root cause:** all behaviour in one place, which breaks the open/closed principle.

```java
public interface PaymentStrategy { String type(); PaymentResult pay(PaymentRequest r); }

@Service
public class PaymentService {
    private final Map<String, PaymentStrategy> byType;
    public PaymentService(List<PaymentStrategy> all) {
        byType = all.stream().collect(Collectors.toMap(PaymentStrategy::type, s -> s));
    }
    public PaymentResult pay(PaymentRequest r) { return byType.get(r.type()).pay(r); }
}
```

**Verify:** adding “WALLET” is one new class and no other edits. **Practice:** refactor a 4-branch if-else into strategies.

### P018 · Validation rules copy-pasted everywhere (Dev · Medium · Chain of Responsibility)

**Symptom:** Loan application rules differ between web and batch flows. **Root cause:** the same checks were duplicated and drifted apart.

```java
public interface Rule { Optional<String> check(Application a); }
@Component class AgeRule implements Rule { public Optional<String> check(Application a) {
    return a.age() < 21 ? Optional.of("Age below 21") : Optional.empty(); } }

List<String> errors = rules.stream().map(r -> r.check(app)).flatMap(Optional::stream).toList();
```

**Verify:** both flows inject the same `List<Rule>`. **Practice:** build 5 rules and reuse them in a REST API and a batch job.

### P019 · New ObjectMapper per request (Prod · Easy)

**Symptom:** High CPU and allocation in JSON handling. **Root cause:** `new ObjectMapper()` inside a method; it’s expensive to build and is thread-safe to share.

```java
@Service
class EventPublisher {
    private final ObjectMapper mapper;            // inject Spring's configured bean
    EventPublisher(ObjectMapper mapper) { this.mapper = mapper; }
}
```

**Verify:** allocation profile and p95 latency improve. **Practice:** load test both versions with k6.

### P020 · Constructor with 9 parameters swaps two values (Dev · Easy · Builder pattern)

**Symptom:** City and state got swapped in production addresses. **Root cause:** a telescoping constructor with several String parameters in a row.

```java
@Builder
public record Address(String line1, String line2, String city, String state, String pincode) {}

Address a = Address.builder().line1("12 MG Road").city("Bengaluru").state("KA").pincode("560001").build();
```

**Verify:** named fields make the mix-up impossible to miss in review. **Practice:** refactor a DTO to a builder.

## 2. Memory & JVM Problems (P021–P040)

Run the practice apps with a small heap (`-Xmx256m`) so problems show up fast. Use VisualVM or JDK Mission Control to watch the heap, and Eclipse MAT for heap dumps.

### P021 · OutOfMemoryError from findAll() on a big table (Prod · Medium)

**Symptom:** Nightly job dies with `java.lang.OutOfMemoryError: Java heap space`. **Root cause:** `repo.findAll()` loads 5M entities into memory at once.

```java
@Query("select o from Order o where o.status = :s")
@QueryHints(@QueryHint(name = HINT_FETCH_SIZE, value = "1000"))
Stream<Order> streamByStatus(@Param("s") Status s);

@Transactional(readOnly = true)
public void export() {
    try (Stream<Order> orders = repo.streamByStatus(PAID)) {
        orders.forEach(o -> { writer.write(o); entityManager.detach(o); });
    }
}
```

**Verify:** heap stays flat in VisualVM during the run. **Practice:** seed 2M rows, run with `-Xmx256m`.

### P022 · Static HashMap cache grows forever (Prod · Medium)

**Symptom:** Heap creeps up for days, then OOM; a restart “fixes” it. **Root cause:** `static Map<String, Object> CACHE` with no size limit or expiry.

```java
private final Cache<String, Product> cache = Caffeine.newBuilder()
    .maximumSize(10_000)
    .expireAfterWrite(Duration.ofMinutes(30))
    .recordStats()
    .build();
```

**Verify:** heap dump no longer shows a giant HashMap as the dominator. **Practice:** fill a static map with random keys under load, take a heap dump, find it in MAT.

### P023 · ThreadLocal leaks between requests (Prod · Hard)

**Symptom:** User A occasionally sees user B’s tenant data, and memory grows. **Root cause:** a ThreadLocal set in a filter is never cleared; pooled Tomcat threads carry it to the next request.

```java
public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain) throws IOException, ServletException {
    try {
        TenantContext.set(resolveTenant(req));
        chain.doFilter(req, res);
    } finally {
        TenantContext.clear();   // always
    }
}
```

**Verify:** a test firing alternating tenants on a 1-thread pool. **Practice:** set `server.tomcat.threads.max=2` and reproduce the data leak.

### P024 · Batch job slows down and runs out of memory (Prod · Medium)

**Symptom:** Import of 500k rows starts fast, becomes slower every minute, then OOM. **Root cause:** every saved entity stays in the Hibernate persistence context, and dirty checking gets slower as it grows.

```java
for (int i = 0; i < rows.size(); i++) {
    em.persist(map(rows.get(i)));
    if (i % 500 == 0) { em.flush(); em.clear(); }
}
// plus: spring.jpa.properties.hibernate.jdbc.batch_size=500
```

**Verify:** constant rows/second throughout the run. **Practice:** import 500k rows with and without flush/clear.

### P025 · Reading a 2 GB file with readAllLines (Prod · Easy)

**Symptom:** Bank file processing crashes on month-end files only. **Root cause:** `Files.readAllLines` holds the whole file in memory.

```java
try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
    lines.skip(1).map(this::parse).forEach(this::process);
}
```

**Verify:** memory stays flat with a 2 GB file. **Practice:** generate a 1 GB CSV and process it with `-Xmx256m`.

### P026 · Pod OOMKilled (exit 137) but heap looks fine (Prod · Hard)

**Symptom:** Kubernetes kills the pod; Grafana shows heap at only 60%. **Root cause:** the container limit counts heap + metaspace + thread stacks + direct buffers + code cache. `-Xmx` equal to the pod limit leaves no room for the rest.

```yaml
resources:
  limits: { memory: "1Gi" }
env:
  - name: JAVA_TOOL_OPTIONS
    value: "-XX:MaxRAMPercentage=70 -XX:MaxMetaspaceSize=192m -Xss512k"
```

**Verify:** `kubectl describe pod` shows no new OOMKilled; Native Memory Tracking (`-XX:NativeMemoryTracking=summary`) explains the total. **Practice:** run with `-Xmx1g` in a 1Gi container and load it.

### P027 · Metaspace OOM after a few days (Prod · Hard)

**Symptom:** `OutOfMemoryError: Metaspace`. **Root cause:** a new `JAXBContext` (or dynamic proxy / script engine) created per request generates new classes every time.

```java
private static final JAXBContext CTX = createContext();   // create once, reuse
Unmarshaller u = CTX.createUnmarshaller();               // cheap, per call
```

**Verify:** loaded class count (JMX `ClassLoading`) stays flat. **Practice:** create a JAXBContext in a loop and watch the class count rise.

### P028 · WebClient fails with DataBufferLimitException / direct memory errors (Prod · Hard)

**Symptom:** Large downstream responses fail, or `OutOfDirectMemoryError` appears in Netty. **Root cause:** whole responses are buffered in memory, or buffers aren’t released when the body is ignored.

```java
WebClient.builder()
    .codecs(c -> c.defaultCodecs().maxInMemorySize(5 * 1024 * 1024))
    .build();
// always consume or release the body: .retrieve().toBodilessEntity() when you don't need it
```

**Verify:** no buffer leak warnings with `-Dio.netty.leakDetection.level=paranoid` in a test. **Practice:** call an endpoint returning 20 MB JSON.

### P029 · GC pauses cause p99 latency spikes (Prod · Hard)

**Symptom:** p50 is 40 ms but p99 jumps to 900 ms every few minutes. **Root cause:** long G1 pauses from huge allocations (big byte arrays, humongous objects) or a heap that’s too small.

```bash
# find it
-Xlog:gc*:file=gc.log:time,uptime
# options after analysis
-XX:+UseZGC -XX:+ZGenerational      # Java 21: sub-ms pauses
```

**Verify:** GC log (load it in GCeasy) and p99 in Grafana before/after. **Practice:** allocate 10 MB arrays per request and load test.

### P030 · Event listeners never unregistered (Prod · Medium)

**Symptom:** Memory grows with every WebSocket connection or every user session. **Root cause:** a listener is added to a long-lived publisher on connect but never removed on disconnect.

```java
public void afterConnectionEstablished(WebSocketSession s) { bus.register(s.getId(), listenerFor(s)); }
public void afterConnectionClosed(WebSocketSession s, CloseStatus st) { bus.unregister(s.getId()); }
```

**Verify:** listener count metric goes back to 0 after the clients disconnect. **Practice:** open and close 10k connections with a script.

### P031 · Big JSON response built fully in memory (Prod · Medium)

**Symptom:** Export endpoint spikes memory and sometimes times out. **Root cause:** a `List` of 1M DTOs is built, then serialized all at once.

```java
@GetMapping(value = "/export", produces = "application/x-ndjson")
public StreamingResponseBody export() {
    return out -> {
        try (Stream<OrderDto> s = service.streamAll()) {
            s.forEach(dto -> { mapper.writeValue(out, dto); out.write('\n'); });
        }
    };
}
```

**Verify:** heap flat; the first bytes arrive immediately. **Practice:** export 1M rows both ways.

### P032 · Excel export OOM with Apache POI (Prod · Medium)

**Symptom:** “Download report” crashes for large months. **Root cause:** `XSSFWorkbook` keeps every cell object in memory.

```java
try (SXSSFWorkbook wb = new SXSSFWorkbook(100)) {   // keep 100 rows in memory, rest flushed to disk
    Sheet sheet = wb.createSheet("Orders");
    // write rows...
    wb.write(response.getOutputStream());
    wb.dispose();                                      // delete temp files
}
```

**Verify:** a 500k-row export with `-Xmx512m` works. **Practice:** build both versions.

### P033 · Image upload resize crashes the service (Prod · Medium)

**Symptom:** One 50-megapixel photo upload takes down the pod. **Root cause:** a decoded image needs width × height × 4 bytes (\~200 MB), with no size checks.

```yaml
spring.servlet.multipart.max-file-size: 10MB
```

```java
if (width * height > 25_000_000) throw new BadRequestException("Image too large");
// resize via a library like Thumbnailator, or offload to an async worker / image service
```

**Verify:** large uploads rejected with 400; memory stable. **Practice:** upload a huge PNG.

### P034 · Large HttpSession objects in a clustered app (Prod · Medium)

**Symptom:** Memory high and session replication slow; scaling up doesn’t help. **Root cause:** whole entity graphs and search results are stored in the session.

```java
// Keep only ids/flags in session, or go stateless with JWT
session.setAttribute("cartId", cart.getId());   // not the whole Cart graph
```

**Verify:** session size metric (Spring Session + Redis key size) drops. **Practice:** store a 1 MB object per session and simulate 1000 users.

### P035 · “Too many open files” (Prod · Medium)

**Symptom:** After a few hours, file uploads and even DB connections fail with `IOException: Too many open files`. **Root cause:** streams opened but not closed on error paths.

```java
try (InputStream in = Files.newInputStream(path);
     OutputStream out = storage.openOutput(key)) {
    in.transferTo(out);
}
```

**Verify:** `lsof -p <pid> | wc -l` stays stable. **Practice:** open files in a loop without closing and watch `lsof`.

### P036 · JDBC connection leak hangs the API (Prod · Hard)

**Symptom:** All requests hang; logs show `Connection is not available, request timed out after 30000ms`. **Root cause:** custom JDBC code doesn’t close connections on an exception path.

```yaml
spring.datasource.hikari.leak-detection-threshold: 20000   # logs the stack of the leaking code
```

```java
try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement(SQL)) { ... }
// better: use JdbcTemplate, which always closes
```

**Verify:** Hikari metrics `hikaricp_connections_active` returns to normal. **Practice:** leak one connection per request with pool size 5.

### P037 · OOM at 3 a.m. and no evidence left (Prod · Medium)

**Symptom:** Pod restarted after an OOM; nobody knows why. **Root cause:** no heap dump or GC log was configured.

```bash
-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps/ -XX:+ExitOnOutOfMemoryError
-Xlog:gc*:file=/dumps/gc.log:time,uptime:filecount=5,filesize=20m
# mount /dumps as a persistent volume
```

**Verify:** force an OOM in staging and check the dump exists. **Practice:** analyse the dump in Eclipse MAT → Leak Suspects report.

### P038 · Old Java 8 app in Docker uses the host’s memory (Prod · Medium)

**Symptom:** The container gets killed; the JVM thinks it has 64 GB. **Root cause:** Java before 8u191 doesn’t read cgroup limits, so its default heap is based on host RAM.

```bash
# upgrade to 8u191+ / 11+ (container support is on by default) and set
-XX:MaxRAMPercentage=70
```

**Verify:** `java -XX:+PrintFlagsFinal -version | grep MaxHeapSize` inside the container. **Practice:** compare an old 8u image and a 21 image.

### P039 · Data mixing between users in a singleton bean (Prod · Hard)

**Symptom:** Wrong totals under load, plus slow memory growth. **Root cause:** a `@Service` has an instance field `List<Item> items`; singletons are shared by all requests.

```java
@Service
class PriceService {
    // no mutable instance state
    public Money total(List<Item> items) { return items.stream().map(Item::price).reduce(Money.ZERO, Money::add); }
}
```

**Verify:** a concurrent test with 50 threads gives correct totals. **Practice:** write the buggy version and break it with k6.

### P040 · Duplicate strings eat 30% of the heap (Prod · Medium)

**Symptom:** Heap dump shows millions of identical strings like “ACTIVE” and “IN”. **Root cause:** values loaded from files/DB create a new String each time.

```java
enum Status { ACTIVE, INACTIVE }       // use enums for fixed values
// or JVM flag with G1: -XX:+UseStringDeduplication
```

**Verify:** MAT’s “duplicate strings” query drops. **Practice:** load 2M rows with status strings, compare heap with enum mapping.

## 3. Concurrency & Threading (P041–P060)

Concurrency bugs rarely show up in a single manual test. Reproduce them with k6/JMeter or a JUnit test that fires 100 threads through a `CountDownLatch`. Take thread dumps with `jstack <pid>` or `/actuator/threaddump`.

### P041 · Stock goes negative during a flash sale (Prod · Hard)

**Symptom:** 100 items in stock, 117 orders accepted. **Root cause:** read-check-write: two requests both read stock = 1, both decrement.

```java
@Modifying
@Query("update Product p set p.stock = p.stock - :qty where p.id = :id and p.stock >= :qty")
int reserve(@Param("id") Long id, @Param("qty") int qty);   // atomic in the DB

if (repo.reserve(id, qty) == 0) throw new OutOfStockException(id);
```

**Verify:** a test with 200 parallel orders on stock 100 gives exactly 100 successes. **Practice:** build the naive version first and break it.

### P042 · Wrong dates under load from a shared SimpleDateFormat (Prod · Medium)

**Symptom:** Random wrong dates or `NumberFormatException` only in prod. **Root cause:** a `static SimpleDateFormat` is not thread-safe.

```java
private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy"); // immutable, thread-safe
LocalDate d = LocalDate.parse(text, FMT);
```

**Verify:** a 100-thread parse test produces no errors. **Practice:** reproduce the failure with the old class.

### P043 · Deadlock in money transfer (Prod · Hard)

**Symptom:** Transfers hang; the thread dump says “Found one Java-level deadlock”. **Root cause:** transfer(A→B) locks A then B while transfer(B→A) locks B then A.

```java
void transfer(Account from, Account to, long amt) {
    Account first = from.id() < to.id() ? from : to;     // always lock in the same order
    Account second = first == from ? to : from;
    synchronized (first) { synchronized (second) { from.debit(amt); to.credit(amt); } }
}
```

**Verify:** a stress test of 10k random transfers finishes. **Practice:** cause the deadlock, read it in `jstack`, then fix it. (The DB version of this is in P073.)

### P044 · Thousands of threads created under load (Prod · Hard)

**Symptom:** `OutOfMemoryError: unable to create native thread`. **Root cause:** `Executors.newCachedThreadPool()` creates a new thread for every task when all are busy.

```java
ExecutorService pool = new ThreadPoolExecutor(
    10, 20, 60, TimeUnit.SECONDS,
    new ArrayBlockingQueue<>(500),                 // bounded
    new ThreadFactoryBuilder().setNameFormat("report-%d").build(),
    new ThreadPoolExecutor.CallerRunsPolicy());   // back-pressure instead of crash
```

**Verify:** thread count metric (`jvm_threads_live`) stays bounded. **Practice:** submit 10k slow tasks to both pools.

### P045 · Fixed pool with unbounded queue hides overload (Prod · Medium)

**Symptom:** No errors, but tasks complete 20 minutes late and memory grows. **Root cause:** `newFixedThreadPool` uses an unbounded `LinkedBlockingQueue`, so work piles up silently.

```java
// Bounded queue + rejection + metrics
ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
ex.setCorePoolSize(10); ex.setMaxPoolSize(20); ex.setQueueCapacity(200);
ex.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
// expose queue size via Micrometer: ExecutorServiceMetrics.monitor(registry, ex.getThreadPoolExecutor(), "report")
```

**Verify:** a queue size alert fires before users notice. **Practice:** graph queue size in Grafana under load.

### P046 · CompletableFuture blocking calls starve the app (Prod · Hard)

**Symptom:** Parallel API calls are slower than sequential under load, and parallel streams elsewhere freeze. **Root cause:** `supplyAsync` without an executor uses the shared ForkJoin common pool (cores - 1 threads) for blocking HTTP calls.

```java
private final Executor ioPool = Executors.newFixedThreadPool(50);           // or virtual threads:
// private final Executor ioPool = Executors.newVirtualThreadPerTaskExecutor();
CompletableFuture.supplyAsync(() -> client.getProfile(id), ioPool);
```

**Verify:** latency under load improves; the common pool is no longer saturated. **Practice:** 3 downstream calls with a 300 ms delay, 100 concurrent users.

### P047 · @Async method runs synchronously (Dev · Easy)

**Symptom:** The email send still blocks the API response. **Root cause:** missing `@EnableAsync`, or the method is called from the same class (self-invocation skips the proxy).

```java
@EnableAsync @Configuration class AsyncConfig {}

@Service class OrderService {
    private final EmailService email;             // separate bean
    public void place(Order o) { save(o); email.sendConfirmation(o); }
}
@Service class EmailService { @Async public void sendConfirmation(Order o) { ... } }
```

**Verify:** log the thread name: it’s `task-1`, not `http-nio-...`. **Practice:** reproduce the self-invocation trap.

### P048 · Errors in @Async methods disappear (Prod · Medium)

**Symptom:** Customers don’t get emails; there’s nothing in the logs. **Root cause:** exceptions thrown in `void @Async` methods aren’t logged by default.

```java
@Configuration @EnableAsync
class AsyncConfig implements AsyncConfigurer {
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (ex, method, params) -> log.error("Async failure in {}", method.getName(), ex);
    }
}
```

**Verify:** a forced exception shows up in the logs and an alert. **Practice:** throw inside an @Async method with and without the handler.

### P049 · User and correlation ID lost in async code (Prod · Medium)

**Symptom:** Audit records from background tasks have `createdBy = null`, and logs lose the trace ID. **Root cause:** SecurityContext and MDC are ThreadLocal-based and don’t move to the new thread.

```java
@Bean ThreadPoolTaskExecutor asyncExecutor() {
    var ex = new ThreadPoolTaskExecutor();
    ex.setTaskDecorator(task -> {
        var ctx = SecurityContextHolder.getContext(); var mdc = MDC.getCopyOfContextMap();
        return () -> { try { SecurityContextHolder.setContext(ctx); if (mdc != null) MDC.setContextMap(mdc); task.run(); }
                       finally { SecurityContextHolder.clearContext(); MDC.clear(); } };
    });
    return ex;
}
```

**Verify:** async logs show the same trace ID as the request. **Practice:** log the user inside an @Async method.

### P050 · ConcurrentModificationException in a shared list (Prod · Medium)

**Symptom:** Random CME from a config/listener list while it’s being iterated. **Root cause:** one thread iterates an `ArrayList` while another adds to it.

```java
private final List<Listener> listeners = new CopyOnWriteArrayList<>(); // read-heavy, rare writes
// for read/write-heavy maps: ConcurrentHashMap
```

**Verify:** a concurrent add/iterate test passes. **Practice:** 2 threads, one adding, one looping.

### P051 · Duplicate objects created despite ConcurrentHashMap (Prod · Medium)

**Symptom:** Two connections are created for the same tenant. **Root cause:** `if (!map.containsKey(k)) map.put(k, create())` is check-then-act, not atomic.

```java
Client c = clients.computeIfAbsent(tenantId, this::createClient);  // atomic per key
```

**Verify:** a create counter is 1 per key under a 100-thread test. **Practice:** count `createClient` calls before and after.

### P052 · Half-initialised singleton (Dev · Hard)

**Symptom:** Rare NPE on a config object right after startup. **Root cause:** double-checked locking without `volatile` lets other threads see a partially built object.

```java
private static volatile Config instance;   // volatile is essential
// simpler and safe: holder idiom
private static class Holder { static final Config INSTANCE = load(); }
public static Config get() { return Holder.INSTANCE; }
```

**Verify:** code review checklist; jcstress tests if you want proof. **Practice:** explain why `volatile` matters (happens-before).

### P053 · All Tomcat threads stuck on a slow downstream (Prod · Hard)

**Symptom:** Even `/health` times out; the thread dump shows 200 threads waiting in `SocketInputStream.read`. **Root cause:** no read timeout on the HTTP client, and a partner API slowed down.

```java
@Bean RestClient partnerClient() {
    var f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(Duration.ofSeconds(2));
    f.setReadTimeout(Duration.ofSeconds(3));
    return RestClient.builder().requestFactory(f).baseUrl(partnerUrl).build();
}
// + Resilience4j bulkhead so this partner can use max 20 threads
```

**Verify:** with the partner stub delayed 30 s, other endpoints stay fast. **Practice:** WireMock with a fixed delay.

### P054 · One slow @Scheduled job blocks all the others (Prod · Medium)

**Symptom:** The cache refresh job didn’t run for 2 hours. **Root cause:** Spring’s scheduler has a single thread by default, and a long report job holds it.

```yaml
spring.task.scheduling.pool.size: 5
```

**Verify:** logs show jobs running on `scheduling-1..5` in parallel. **Practice:** one job with a `Thread.sleep(60000)` and one every 5 s.

### P055 · Scheduled job runs on every pod (Prod · Medium)

**Symptom:** Customers get 3 identical reminder emails (3 replicas). **Root cause:** `@Scheduled` runs in each instance.

```java
@Scheduled(cron = "0 0 9 * * *", zone = "Asia/Kolkata")
@SchedulerLock(name = "sendReminders", lockAtMostFor = "10m", lockAtLeastFor = "1m")
public void sendReminders() { ... }   // ShedLock with a JDBC or Redis lock provider
```

**Verify:** run 3 instances locally; only one logs the job. **Practice:** docker-compose with 3 replicas.

### P056 · parallelStream inside web requests hurts everyone (Prod · Medium)

**Symptom:** Latency spikes across unrelated endpoints at peak hours. **Root cause:** every request’s `parallelStream()` shares the same small common pool.

```java
// In request paths, prefer sequential streams; parallelise with a dedicated, bounded executor if needed
list.stream().map(this::enrich).toList();
```

**Verify:** p99 under load improves. **Practice:** load test an endpoint using `parallelStream` with blocking calls inside.

### P057 · Background worker never stops (Dev · Medium)

**Symptom:** The app doesn’t shut down cleanly and the worker loop keeps running. **Root cause:** a `boolean running` flag that isn’t `volatile`, so the worker never sees the update.

```java
private volatile boolean running = true;
@PreDestroy void stop() { running = false; }
// better: use ExecutorService.shutdown() + interrupt checks
```

**Verify:** graceful shutdown completes within seconds. **Practice:** run with JIT warmed up and watch the loop hang.

### P058 · synchronized around a slow call kills throughput (Prod · Medium)

**Symptom:** CPU low, latency high, thread dump shows many threads BLOCKED on one monitor. **Root cause:** a `synchronized` method that also does an HTTP call or DB query.

```java
public Token getToken() {
    Token t = cached;                       // volatile field
    if (t != null && !t.isExpired()) return t;
    synchronized (lock) {                    // lock only the refresh
        if (cached == null || cached.isExpired()) cached = authClient.fetch();
        return cached;
    }
}
```

**Verify:** BLOCKED threads disappear from the dumps. **Practice:** 100 threads calling a synchronized method with a 200 ms sleep.

### P059 · Virtual threads don’t help: pinning (Prod · Hard · Java 21)

**Symptom:** After enabling virtual threads, throughput is no better and the app hangs under load. **Root cause:** on Java 21, a virtual thread doing I/O inside `synchronized` pins its carrier thread (fixed in Java 24).

```java
private final ReentrantLock lock = new ReentrantLock();
lock.lock();
try { callRemote(); } finally { lock.unlock(); }
// detect: -Djdk.tracePinnedThreads=full
```

**Verify:** no pinned-thread traces; throughput scales. **Practice:** enable `spring.threads.virtual.enabled` and compare both versions.

### P060 · Two workers process the same pending rows (Prod · Hard)

**Symptom:** Payouts sent twice. **Root cause:** each instance selects `status = 'PENDING'` rows at the same time.

```sql
SELECT * FROM payout WHERE status = 'PENDING'
ORDER BY id LIMIT 50
FOR UPDATE SKIP LOCKED;   -- each worker gets different rows
```

**Verify:** with 3 workers, each payout is processed exactly once (unique constraint on payout\_ref as a safety net). **Practice:** run 3 worker instances on 10k pending rows.

## 4. Database, JPA & SQL (P061–P085)

Turn on SQL visibility for all of these: `spring.jpa.show-sql=true` (dev only), `hibernate.generate_statistics=true`, or datasource-proxy to count queries per request. Seed at least 100k rows, because most DB problems are invisible on 10 rows.

### P061 · N+1 queries on an order list (Prod · Medium)

**Symptom:** `/orders` takes 3 s; the SQL log shows 1 select for orders and 100 more for customers. **Root cause:** lazy `@ManyToOne` customer accessed in a loop while mapping to DTOs.

```java
@EntityGraph(attributePaths = {"customer"})
Page<Order> findByStatus(Status status, Pageable page);
// or: @Query("select o from Order o join fetch o.customer where o.status = :s")
```

**Verify:** query count per request goes from 101 to 1 (assert it in a test with datasource-proxy). **Practice:** seed 1000 orders, compare the timings.

### P062 · JOIN FETCH + pagination loads everything into memory (Prod · Hard)

**Symptom:** Warning `HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory`, and memory spikes. **Root cause:** fetching a `@OneToMany` collection with a page makes Hibernate load all rows and page in Java.

```java
// step 1: page only the ids
Page<Long> ids = repo.findIdsByStatus(status, pageable);
// step 2: fetch those orders with their items
List<Order> orders = repo.findWithItemsByIdIn(ids.getContent());   // join fetch o.items
```

**Verify:** the warning is gone; SQL uses LIMIT. **Practice:** paginate orders with items both ways on 100k orders.

### P063 · MultipleBagFetchException on startup or query (Dev · Medium)

**Symptom:** `cannot simultaneously fetch multiple bags`. **Root cause:** two `List` collections join-fetched in one query, which also creates a cartesian product.

```properties
# fetch collections separately in batches instead of one giant join
spring.jpa.properties.hibernate.default_batch_fetch_size=50
```

**Verify:** no exception; query count stays small (1 + 2 batch queries). **Practice:** Order with items and payments lists.

### P064 · LazyInitializationException in the controller (Dev · Easy)

**Symptom:** `could not initialize proxy - no Session` when mapping to a DTO. **Root cause:** a lazy relation accessed after the transaction ended.

```java
@Transactional(readOnly = true)
public OrderDto get(Long id) {                       // map inside the service transaction
    return mapper.toDto(repo.findWithItemsById(id).orElseThrow());
}
```

**Verify:** works with `open-in-view=false`. **Practice:** switch open-in-view off and fix what breaks.

### P065 · Hidden queries during JSON serialization (Prod · Medium)

**Symptom:** API is slow and the SQL appears after the controller returns. **Root cause:** open-session-in-view (on by default) lets Jackson trigger lazy loads while writing entities.

```yaml
spring.jpa.open-in-view: false   # and return DTOs, never entities
```

**Verify:** all SQL happens in the service layer. **Practice:** return an entity with lazy relations and watch the logs.

### P066 · Missing index makes a common query slow (Prod · Easy)

**Symptom:** “My orders” page slow for big customers. **Root cause:** `WHERE customer_id = ?` does a sequential scan; foreign keys aren’t indexed automatically in Postgres.

```sql
CREATE INDEX CONCURRENTLY idx_order_customer_created ON orders (customer_id, created_at DESC);
```

**Verify:** `EXPLAIN ANALYZE` shows Index Scan; time drops from 2 s to 5 ms. **Practice:** 1M orders, compare the plans before/after.

### P067 · Index exists but isn’t used (Prod · Medium)

**Symptom:** Login by email is slow despite an index on email. **Root cause:** the query uses `LOWER(email) = ?` (or `DATE(created_at) = ?`), and a function on the column skips a normal index.

```sql
CREATE INDEX idx_user_email_lower ON users (LOWER(email));
-- for dates, use a range instead of DATE():
WHERE created_at >= '2026-12-01' AND created_at < '2026-12-02'
```

**Verify:** EXPLAIN shows the index used. **Practice:** test both queries on 1M users.

### P068 · Search with LIKE ‘%term%’ is slow (Prod · Medium)

**Symptom:** Product search takes seconds. **Root cause:** a leading wildcard can’t use a B-tree index.

```sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX idx_product_name_trgm ON product USING gin (name gin_trgm_ops);
-- bigger needs: PostgreSQL full-text search or Elasticsearch/OpenSearch
```

**Verify:** EXPLAIN shows Bitmap Index Scan on the GIN index. **Practice:** 500k products.

### P069 · Deep pages are slow (Prod · Medium)

**Symptom:** Page 1 is 20 ms, page 5000 is 4 s. **Root cause:** `OFFSET 100000` reads and throws away 100k rows.

```java
@Query("select o from Order o where o.id < :lastId order by o.id desc")
List<Order> nextPage(@Param("lastId") long lastId, Pageable limitOnly);   // keyset pagination
```

**Verify:** constant time for any depth. **Practice:** infinite scroll API on 2M rows.

### P070 · COUNT(\*) makes every list page slow (Prod · Medium)

**Symptom:** The list query takes 30 ms but the response takes 2 s. **Root cause:** `Page<T>` runs an extra `SELECT COUNT(*)` on a huge filtered table.

```java
Slice<Order> findByStatus(Status s, Pageable p);   // no count query: "hasNext" only
```

**Verify:** the SQL log shows no count query. **Practice:** compare `Page` vs `Slice` on 5M rows.

### P071 · Loading big columns you don’t show (Prod · Easy)

**Symptom:** List API is slow and DB network traffic is high. **Root cause:** the entity has a large `description`/JSON/blob column loaded for a list that shows only name and price.

```java
public interface ProductRow { Long getId(); String getName(); BigDecimal getPrice(); }
List<ProductRow> findByCategoryId(Long categoryId);   // interface projection
```

**Verify:** the generated SQL selects only 3 columns. **Practice:** add a 50 KB column, compare payload and time.

### P072 · Lost update: two admins overwrite each other (Prod · Medium)

**Symptom:** A price change made by one admin vanished. **Root cause:** both loaded the same row, and the last save silently won.

```java
@Version private Long version;    // optimistic locking
// on conflict Spring throws ObjectOptimisticLockingFailureException → return 409 "Record changed, reload"
```

**Verify:** a test with two concurrent updates gives one 409. **Practice:** send the version to the UI and back on update.

### P073 · Database deadlock errors under load (Prod · Hard)

**Symptom:** `deadlock detected` / `Deadlock found when trying to get lock`. **Root cause:** two transactions update the same rows in opposite order (order then stock vs stock then order).

```java
// 1. same update order everywhere (e.g. sort ids before updating)
ids.stream().sorted().forEach(this::lockAndUpdate);
// 2. retry the whole transaction on deadlock
@Retryable(retryFor = CannotAcquireLockException.class, maxAttempts = 3, backoff = @Backoff(delay = 100))
```

**Verify:** the deadlock count in DB stats (`pg_stat_database.deadlocks`) stops rising. **Practice:** two flows updating rows in opposite order with k6.

### P074 · External API call inside a transaction holds locks (Prod · Hard)

**Symptom:** Order table locks pile up whenever the payment gateway is slow. **Root cause:** `@Transactional` method calls the gateway, so the DB transaction and its row locks stay open for seconds.

```java
public void checkout(Cmd c) {
    Order o = txTemplate.execute(s -> orderService.createPending(c));   // short tx
    PaymentResult r = paymentClient.charge(o);                          // no tx open
    txTemplate.executeWithoutResult(s -> orderService.complete(o.getId(), r)); // short tx
}
```

**Verify:** `pg_stat_activity` shows no long “idle in transaction”. **Practice:** WireMock gateway with a 5 s delay.

### P075 · Data saved even though the method failed (Prod · Medium)

**Symptom:** Half-created orders in the DB. **Root cause:** `@Transactional` on a private method or a call from the same class (no proxy), so there’s no transaction at all.

```java
// put @Transactional on a public method of a separate bean, called from outside
@Service class OrderWriter { @Transactional public void createWithItems(...) { ... } }
```

**Verify:** an integration test that throws midway shows nothing saved. **Practice:** reproduce the self-call trap.

### P076 · No rollback on a checked exception (Prod · Medium)

**Symptom:** Payment record saved even though `PaymentDeclinedException` was thrown. **Root cause:** Spring rolls back only on unchecked exceptions by default.

```java
@Transactional(rollbackFor = Exception.class)
public void pay(...) throws PaymentDeclinedException { ... }
// or make business exceptions extend RuntimeException
```

**Verify:** test asserts no row after the exception. **Practice:** write the test first.

### P077 · Bulk insert is slow even with batch\_size set (Prod · Medium)

**Symptom:** 100k inserts take minutes; the SQL log shows single inserts. **Root cause:** `GenerationType.IDENTITY` disables JDBC insert batching in Hibernate.

```java
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_seq")
@SequenceGenerator(name = "order_seq", sequenceName = "order_seq", allocationSize = 50)
private Long id;
// + hibernate.jdbc.batch_size=50, order_inserts=true; for Postgres add reWriteBatchedInserts=true to the JDBC URL
```

**Verify:** rows/sec up 10x or more. **Practice:** time 100k inserts both ways.

### P078 · “Too many connections” after scaling out (Prod · Medium)

**Symptom:** Scaling from 4 to 12 pods breaks the DB with connection errors. **Root cause:** each pod has a Hikari pool of 30; 12 × 30 = 360 > DB `max_connections` (200).

```yaml
spring.datasource.hikari.maximum-pool-size: 10   # small pools are usually faster
# total = pods × pool ≤ DB limit minus admin headroom; use PgBouncer if you need many pods
```

**Verify:** DB connection count stays under the limit at max HPA replicas. **Practice:** run 5 app instances against a DB with max\_connections=50.

### P079 · User saves, refreshes, sees old data (Prod · Medium)

**Symptom:** “My update disappeared” for a few seconds after saving. **Root cause:** writes go to the primary, reads to a lagging read replica.

```java
@Transactional(readOnly = true)  // routed to replica by a routing DataSource
public ProfileDto get(...) {...}
// Fix: read-your-writes — for N seconds after a user's write, route that user's reads to primary,
// or read from primary for screens right after an edit
```

**Verify:** a test with simulated replica lag. **Practice:** Postgres primary + replica in docker-compose.

### P080 · deleteAll() takes 20 minutes (Prod · Easy)

**Symptom:** Cleanup job is very slow. **Root cause:** `deleteAll(list)` / `deleteByCreatedAtBefore` loads each entity and deletes them one by one.

```java
@Modifying
@Query("delete from AuditLog a where a.createdAt < :cutoff")
int purgeOlderThan(@Param("cutoff") Instant cutoff);
// for huge tables: delete in chunks of 10k, or use partitioning and drop old partitions
```

**Verify:** one DELETE statement in the SQL log. **Practice:** delete 1M rows both ways.

### P081 · Duplicate accounts with the same email (Prod · Medium)

**Symptom:** Two users with the same email after a double-click on Register. **Root cause:** `existsByEmail` then `save` is not atomic.

```sql
CREATE UNIQUE INDEX ux_users_email ON users (LOWER(email));
```

```java
try { repo.save(user); }
catch (DataIntegrityViolationException e) { throw new ConflictException("Email already registered"); }
```

**Verify:** a 50-parallel-request test creates 1 user and 49 409s. **Practice:** fire concurrent registrations.

### P082 · Timestamps shift by 5.5 hours (Prod · Medium)

**Symptom:** Times look correct locally but are wrong in prod and in reports. **Root cause:** a mix of server time zones and `TIMESTAMP WITHOUT TIME ZONE` columns.

```yaml
spring.jpa.properties.hibernate.jdbc.time_zone: UTC
# DB column: timestamptz; Java type: Instant or OffsetDateTime; convert to IST only in the UI
```

**Verify:** the same instant shows correctly from two app servers in different zones. **Practice:** run the app with `-Duser.timezone=Asia/Kolkata` and UTC.

### P083 · Migration locks a big table and causes downtime (Prod · Hard)

**Symptom:** A deploy with a Flyway migration froze writes for 10 minutes. **Root cause:** `CREATE INDEX` / some `ALTER TABLE` operations lock a 50M-row table.

```sql
-- Flyway: mark this migration non-transactional (executeInTransaction=false)
CREATE INDEX CONCURRENTLY idx_orders_status ON orders(status);
-- columns: add nullable → backfill in batches → add constraint later (expand/contract)
```

**Verify:** writes continue during the migration (watch the error rate). **Practice:** run a migration on a 10M-row table while k6 writes.

### P084 · Enum reordered, data corrupted (Dev · Easy)

**Symptom:** After adding a new status in the middle of the enum, old orders show the wrong status. **Root cause:** `@Enumerated` defaults to ORDINAL (stores 0, 1, 2).

```java
@Enumerated(EnumType.STRING)
private OrderStatus status;
```

**Verify:** inserting a new enum value changes nothing in existing rows. **Practice:** reproduce with ORDINAL first.

### P085 · MongoDB document hits the 16 MB limit (Prod · Medium)

**Symptom:** Updates to one popular post start failing. **Root cause:** comments embedded as an ever-growing array inside the post document.

```java
@Document("comments")
record Comment(@Id String id, String postId, String author, String text, Instant createdAt) {}
// index postId + createdAt; page comments separately; keep only a count / last 3 comments in the post
```

**Verify:** document size stays small (`Object.bsonsize` in mongosh). **Practice:** insert 200k comments into one post.

## 5. Spring Boot & REST API Problems (P086–P105)

### P086 · App won't start: circular dependency (Dev · Medium)

**Symptom:** `The dependencies of some of the beans in the application context form a cycle`. **Root cause:** OrderService needs PaymentService and PaymentService needs OrderService (cycles are banned by default since Boot 2.6).

```java
// Break the cycle: move the shared logic to a third bean, or use an event instead of a direct call
applicationEventPublisher.publishEvent(new PaymentCompleted(orderId));
@EventListener void on(PaymentCompleted e) { orderService.markPaid(e.orderId()); }
```

**Verify:** app starts without `spring.main.allow-circular-references=true`. **Practice:** create the cycle, then refactor it with events.

### P087 · NoSuchBeanDefinitionException for a class that clearly exists (Dev · Easy)

**Symptom:** `No qualifying bean of type 'ReportService'`. **Root cause:** the class sits outside the main application's package, so component scanning never finds it (or the annotation is missing).

```java
// Main class in the root package: com.company.app
@SpringBootApplication    // scans com.company.app.**
public class App { ... }
// or explicitly: @SpringBootApplication(scanBasePackages = "com.company")
```

**Verify:** context loads in a `@SpringBootTest`. **Practice:** move a service to another package and watch it fail.

### P088 · NoUniqueBeanDefinitionException after adding a second implementation (Dev · Easy)

**Symptom:** Startup fails after adding `SmsNotifier` next to `EmailNotifier`. **Root cause:** two beans of type `Notifier`; Spring can't choose.

```java
@Primary @Service class EmailNotifier implements Notifier {}
// or at the injection point:
public AlertService(@Qualifier("smsNotifier") Notifier notifier) {...}
// or inject all: List<Notifier> notifiers
```

**Verify:** context loads; the right bean is used. **Practice:** add a second implementation.

### P089 · Config works locally, ignored in prod (Prod · Medium)

**Symptom:** Prod still points to the dev URL. **Root cause:** wrong env var name. Spring maps `payment.base-url` to `PAYMENT_BASEURL` (dots become underscores, dashes are dropped). Someone set `PAYMENT_BASE_URL`, which maps to `payment.base.url`, so it was silently ignored.

```yaml
# prefer @ConfigurationProperties with simple names, and check what was actually bound:
management.endpoint.configprops.show-values: when-authorized
# GET /actuator/configprops or /actuator/env (secured!) shows the winning property source
```

**Verify:** `/actuator/env` shows the property coming from the environment. **Practice:** override a property with an env var in docker-compose.

### P090 · DB password committed to Git (Prod · Medium · Security)

**Symptom:** A security scan finds secrets in `application-prod.yml`. **Root cause:** secrets kept in config files inside the repo.

```yaml
spring.datasource.password: ${DB_PASSWORD}   # injected from K8s Secret / Vault / Key Vault
```

**Verify:** gitleaks or trufflehog in CI finds nothing; the old password is rotated (it's in Git history forever). **Practice:** add gitleaks as a pre-commit hook.

### P091 · Validation annotations do nothing (Dev · Easy)

**Symptom:** Empty name and invalid email saved to the DB. **Root cause:** missing `spring-boot-starter-validation`, missing `@Valid` on the body, or nested objects without `@Valid`.

```java
public record CreateCustomer(@NotBlank String name, @Email String email, @Valid @NotNull AddressDto address) {}

@PostMapping public CustomerDto create(@Valid @RequestBody CreateCustomer req) { ... }
```

**Verify:** invalid requests return 400 with field errors. **Practice:** remove each piece and see what breaks.

### P092 · Stack traces leaked to the client (Prod · Medium)

**Symptom:** API error responses show SQL and class names. **Root cause:** no global exception handling, and default error attributes are too verbose.

```java
@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage()); }
    @ExceptionHandler(Exception.class)
    ProblemDetail unknown(Exception e) { log.error("Unhandled", e); return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong"); }
}
```

**Verify:** responses have a consistent shape and no internals. **Practice:** throw a SQL error and check the response.

### P093 · StackOverflowError when returning an entity (Dev · Easy)

**Symptom:** `Infinite recursion (StackOverflowError)` from Jackson. **Root cause:** a bidirectional relation: Order → items → order → items...

```java
// Return DTOs instead of entities
public record OrderDto(Long id, List<ItemDto> items) {}
public record ItemDto(Long id, String sku, int qty) {}   // no back-reference
```

**Verify:** the endpoint returns clean JSON. **Practice:** return the entity first to see the error.

### P094 · Dates come back as numbers or shifted (Dev · Easy)

**Symptom:** Angular receives `[2026,12,20,10,30]` or a time 5:30 hours off. **Root cause:** Jackson date settings and missing zone info.

```yaml
spring.jackson.serialization.write-dates-as-timestamps: false
# send Instant/OffsetDateTime → "2026-12-20T05:00:00Z"; let the browser show local time
```

**Verify:** a JSON contract test on the date format. **Practice:** return LocalDateTime vs Instant and compare.

### P095 · User makes themselves ADMIN through the profile API (Prod · Hard · Security)

**Symptom:** A user's role changed to ADMIN without any admin action. **Root cause:** mass assignment: `@RequestBody User user` binds every field, including `role`.

```java
public record UpdateProfile(@NotBlank String name, @Pattern(regexp = "\\d{10}") String phone) {}
// map only allowed fields onto the entity; role changes only via an admin endpoint
```

**Verify:** a test sending `"role":"ADMIN"` has no effect. **Practice:** exploit the entity-binding version yourself.

### P096 · File upload fails with 413 in prod only (Prod · Easy)

**Symptom:** 5 MB uploads work locally, fail in prod with 413. **Root cause:** limits at several layers: Spring multipart (1 MB default), Nginx/Ingress (1 MB default), the gateway.

```yaml
spring.servlet.multipart.max-file-size: 20MB
spring.servlet.multipart.max-request-size: 25MB
# Ingress annotation: nginx.ingress.kubernetes.io/proxy-body-size: "25m"
```

**Verify:** upload through the full prod path (ingress → app). **Practice:** put Nginx in front of the app in docker-compose.

### P097 · CORS error only from the deployed Angular app (Prod · Easy)

**Symptom:** "blocked by CORS policy" in the browser; Postman works. **Root cause:** the prod origin isn't allowed, or Spring Security blocks the preflight OPTIONS request.

```java
@Bean CorsConfigurationSource cors() {
    var c = new CorsConfiguration();
    c.setAllowedOrigins(List.of("https://app.example.com"));
    c.setAllowedMethods(List.of("GET","POST","PUT","PATCH","DELETE","OPTIONS"));
    c.setAllowedHeaders(List.of("Authorization","Content-Type","X-Correlation-Id"));
    var s = new UrlBasedCorsConfigurationSource(); s.registerCorsConfiguration("/api/**", c); return s;
}
// and http.cors(Customizer.withDefaults()) in the SecurityFilterChain
```

**Verify:** the preflight returns 200 with the right headers. **Practice:** serve Angular from another port.

### P098 · Double-click creates two payments (Prod · Medium)

**Symptom:** Customer charged twice. **Root cause:** POST is not idempotent and the client or network retried.

```java
@PostMapping("/payments")
public PaymentDto pay(@RequestHeader("Idempotency-Key") String key, @RequestBody PayRequest r) {
    return idempotency.execute(key, () -> paymentService.pay(r));   // stores key → response, unique index on key
}
```

**Verify:** two calls with the same key return the same response and one charge. **Practice:** fire the same request twice in parallel.

### P099 · Backend release breaks the mobile app (Prod · Medium)

**Symptom:** Old app versions crash after a deploy. **Root cause:** a field was renamed or removed in the response.

```text
Rules: only add fields; never rename or remove in place; new shape goes in /api/v2;
keep v1 until usage (by access logs) is ~0; add contract tests (Spring Cloud Contract / Pact)
```

**Verify:** contract tests run in CI against the consumer expectations. **Practice:** write a Pact test for one endpoint.

### P100 · /actuator/env and /heapdump open to the internet (Prod · Hard · Security)

**Symptom:** A pentest downloads a heap dump containing passwords and tokens. **Root cause:** `management.endpoints.web.exposure.include=*` with no security.

```yaml
management:
  server.port: 8081                       # separate port, not exposed via ingress
  endpoints.web.exposure.include: health,info,prometheus
```

**Verify:** the public URL `/actuator/heapdump` returns 404. **Practice:** check what `include=*` exposes locally.

### P101 · Requests fail during every deployment (Prod · Medium)

**Symptom:** A spike of 502/503 errors for \~30 s at each rollout. **Root cause:** pods are killed while requests are in flight, and the load balancer still sends traffic to terminating pods.

```yaml
server.shutdown: graceful
spring.lifecycle.timeout-per-shutdown-phase: 30s
# Kubernetes:
lifecycle: { preStop: { exec: { command: ["sh","-c","sleep 10"] } } }
terminationGracePeriodSeconds: 45
```

**Verify:** run k6 during a rollout and see 0 errors. **Practice:** do a rolling update in kind/minikube under load.

### P102 · Can't trace one user's request across logs (Prod · Medium)

**Symptom:** The incident takes hours because logs from 5 services can't be linked. **Root cause:** no trace or correlation ID; plain-text logs.

```yaml
# Boot 3: micrometer-tracing-bridge-otel + structured JSON logging
logging.structured.format.console: ecs     # Spring Boot 3.4+
logging.pattern.correlation: "[${spring.application.name:},%X{traceId:-},%X{spanId:-}] "
```

**Verify:** search one traceId in Kibana/Loki and see all services. **Practice:** 2 services + Zipkin in docker-compose.

### P103 · First requests after deploy are very slow (Prod · Medium)

**Symptom:** p99 spikes for 2 minutes after each deployment. **Root cause:** a cold JVM (JIT not warmed up), lazy-initialised beans, an empty connection pool and empty caches.

```yaml
spring.datasource.hikari.minimum-idle: 5
# warm up critical paths in an ApplicationReadyEvent listener before readiness=UP,
# use a startupProbe; consider CDS / AOT for faster startup
```

**Verify:** p99 right after deploy matches steady state. **Practice:** measure the first 100 requests after a restart.

### P104 · Outbound calls queue up with only 2 at a time (Prod · Hard)

**Symptom:** Calls to one partner are slow under load though the partner is fine. **Root cause:** the Apache HttpClient connection pool defaults to a few connections per route (historically 2 per route, 20 total).

```java
var cm = PoolingHttpClientConnectionManagerBuilder.create()
    .setMaxConnTotal(200).setMaxConnPerRoute(50).build();
var client = HttpClients.custom().setConnectionManager(cm).build();
RestClient.builder().requestFactory(new HttpComponentsClientHttpRequestFactory(client)).build();
```

**Verify:** pool metrics show no pending connections. **Practice:** 100 concurrent calls to a slow stub.

### P105 · Logging filter breaks request bodies (Dev · Medium)

**Symptom:** After adding request logging, controllers get an empty body. **Root cause:** the filter read the input stream, which can be read only once.

```java
var wrapped = new ContentCachingRequestWrapper(request);
chain.doFilter(wrapped, response);
String body = new String(wrapped.getContentAsByteArray(), StandardCharsets.UTF_8); // log after the chain, mask PII
```

**Verify:** body is logged and the controller still works. **Practice:** write the broken filter first.

## 6. Microservices, Resilience & Design Patterns (P106–P125)

For practice, run 3 small services (order, payment, inventory) plus WireMock for third parties in docker-compose. Toxiproxy or WireMock delays let you inject slowness and failures on purpose.

### P106 · One slow service takes the whole system down (Prod · Hard)

**Symptom:** Inventory slows down and order, cart and checkout all start timing out. **Root cause:** callers keep waiting and retrying, so their threads fill up: a cascading failure.

```java
@CircuitBreaker(name = "inventory", fallbackMethod = "stockUnknown")
@TimeLimiter(name = "inventory")
public CompletableFuture<Stock> stock(String sku) { return CompletableFuture.supplyAsync(() -> client.stock(sku), ioPool); }
private CompletableFuture<Stock> stockUnknown(String sku, Throwable t) { return CompletableFuture.completedFuture(Stock.unknown(sku)); }
```

```yaml
resilience4j.circuitbreaker.instances.inventory: { slidingWindowSize: 20, failureRateThreshold: 50, waitDurationInOpenState: 30s }
```

**Verify:** with inventory delayed 10 s, order stays fast and shows the fallback. **Practice:** Toxiproxy latency on the inventory service.

### P107 · Retries make an outage worse (Prod · Hard)

**Symptom:** A downstream recovers, then falls over again immediately. **Root cause:** retry storms: gateway, service and client each retry 3 times, which is 27x traffic, all at the same moment.

```yaml
resilience4j.retry.instances.payment:
  maxAttempts: 3
  waitDuration: 200ms
  enableExponentialBackoff: true
  enableRandomizedWait: true          # jitter spreads retries out
  retryExceptions: [java.net.SocketTimeoutException, org.springframework.web.client.HttpServerErrorException]
# retry at ONE layer only; never retry 4xx or non-idempotent calls without an idempotency key
```

**Verify:** the downstream request rate during recovery stays near normal. **Practice:** graph requests on the stub while it flaps.

### P108 · Order confirmed but payment failed (Prod · Hard · Saga)

**Symptom:** Orders stuck as CONFIRMED with no payment; stock reserved forever. **Root cause:** multi-service flow with no compensation when a later step fails.

```java
@KafkaListener(topics = "payment-events")
public void onPayment(PaymentEvent e) {
    switch (e) {
        case PaymentSucceeded s -> orderService.confirm(s.orderId());
        case PaymentFailed f -> { orderService.cancel(f.orderId(), f.reason());
                                  publisher.publish(new ReleaseStock(f.orderId())); }   // compensation
    }
}
```

**Verify:** a forced payment failure leaves the order CANCELLED and stock released. **Practice:** build a 3-service choreography saga.

### P109 · Order saved but the event was never published (Prod · Hard · Outbox)

**Symptom:** Inventory never hears about some orders. **Root cause:** dual write: the DB commit succeeds, then `kafkaTemplate.send` fails (or the reverse).

```java
@Transactional
public Order place(Cmd c) {
    Order o = orderRepo.save(Order.from(c));
    outboxRepo.save(new OutboxEvent("Order", o.getId(), "OrderPlaced", json(o)));  // same transaction
    return o;
}
// a relay (scheduled poller or Debezium CDC) publishes unsent outbox rows and marks them sent
```

**Verify:** kill Kafka during order creation; events are published once it’s back. **Practice:** implement the poller with `FOR UPDATE SKIP LOCKED`.

### P110 · Page needs 200 remote calls (Prod · Medium)

**Symptom:** Cart page takes 6 s. **Root cause:** a loop calls the pricing service once per item.

```java
// pricing service: POST /prices/batch  { "skus": [...] }
Map<String, Price> prices = pricingClient.batch(cart.skus());
cart.items().forEach(i -> i.setPrice(prices.get(i.sku())));
```

**Verify:** 1 call per page instead of N; latency drops. **Practice:** a cart with 100 items, both versions.

### P111 · Services share one database and block each other (Prod · Hard)

**Symptom:** A reporting query from one service locks tables used by checkout; a schema change in one service breaks another. **Root cause:** shared database, which means tight coupling at the data level.

```text
Fix path: each service owns its schema/tables (separate DB user with no access to others) →
other services get data via API or events → reporting reads from a separate replica/warehouse
```

**Verify:** DB permissions prove no cross-service table access. **Practice:** split one shared schema into two.

### P112 · Traffic sent to instances that are starting or dead (Prod · Medium)

**Symptom:** Short bursts of 503s after scaling or restarts. **Root cause:** instances receive traffic before they’re ready, or stay registered after dying.

```yaml
management.endpoint.health.probes.enabled: true
# K8s readinessProbe → /actuator/health/readiness, livenessProbe → /actuator/health/liveness
# include DB/Kafka in readiness, NOT in liveness
```

**Verify:** no errors while scaling 2 → 10 pods under load. **Practice:** add a 20 s startup delay and watch the readiness gate work.

### P113 · Different behaviour in QA and prod (Prod · Medium)

**Symptom:** A feature works in QA but not prod; nobody knows which config differs. **Root cause:** configs copied by hand into each environment and drifting apart.

```text
One image for all envs + config in Git (Helm values per env / Spring Cloud Config) +
CI diff of values between envs + /actuator/info showing the build version and config version
```

**Verify:** a config diff report is part of each release. **Practice:** Helm values-qa.yaml vs values-prod.yaml.

### P114 · Gateway returns 504 while the service is still working (Prod · Medium)

**Symptom:** The user sees a timeout, but the order was created anyway, so a retry creates a duplicate. **Root cause:** misaligned timeouts: gateway 10 s, service → downstream 30 s.

```text
Timeout budget from the outside in: client 15s > gateway 10s > service 8s > downstream call 3s (+1 retry)
Plus an idempotency key, so a client retry is safe (P098)
```

**Verify:** inner timeouts always fire before outer ones. **Practice:** draw the call chain with timeouts and test with delays.

### P115 · Valid tokens rejected as expired or “not yet valid” (Prod · Medium)

**Symptom:** Random 401s between services. **Root cause:** server clocks drift by a few minutes, so JWT `exp`/`nbf` checks fail.

```java
var decoder = NimbusJwtDecoder.withIssuerLocation(issuer).build();
decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
    new JwtTimestampValidator(Duration.ofSeconds(60)), new JwtIssuerValidator(issuer)));  // small clock skew allowance
// and fix the root cause: NTP/chrony on all nodes
```

**Verify:** 401 rate drops to normal. **Practice:** issue a token with `nbf` 30 s in the future.

### P116 · Producer changed an event and consumers crash (Prod · Hard)

**Symptom:** After a release, consumers fail to deserialize events. **Root cause:** a field was renamed or its type changed in the event.

```text
Avro/Protobuf + Schema Registry with BACKWARD compatibility → incompatible schema rejected at produce time.
JSON: only add optional fields; consumers use @JsonIgnoreProperties(ignoreUnknown = true);
breaking change → new event type or topic version (order-events.v2)
```

**Verify:** CI checks schema compatibility. **Practice:** break a schema and watch the registry reject it.

### P117 · Downstream 404 becomes our 500 (Prod · Easy)

**Symptom:** “Customer not found” from a downstream appears to users as a server error. **Root cause:** the Feign client throws a generic `FeignException` for every non-2xx response.

```java
@Bean ErrorDecoder errorDecoder() {
    return (method, resp) -> switch (resp.status()) {
        case 404 -> new NotFoundException("Customer not found");
        case 409 -> new ConflictException("Conflict from customer-service");
        default -> new ErrorDecoder.Default().decode(method, resp);
    };
}
```

**Verify:** our API returns 404 with a clear message. **Practice:** stub the downstream returning 404.

### P118 · One tenant’s heavy reports slow everyone (Prod · Hard · Bulkhead)

**Symptom:** When one big client runs reports, every client’s API is slow. **Root cause:** reports and normal requests share the same threads and DB pool.

```yaml
resilience4j.bulkhead.instances.reports: { maxConcurrentCalls: 5, maxWaitDuration: 0 }
# better: move reports to an async job queue and run them on a read replica
```

**Verify:** normal API p95 is unchanged while 50 reports run. **Practice:** load both workloads together.

### P119 · Latency adds up across a long call chain (Prod · Medium)

**Symptom:** A → B → C → D, each 200 ms, so the user waits 800 ms+; one failure fails all. **Root cause:** synchronous chains for work the user doesn’t need to wait for.

```text
Keep only what the user must see synchronously; publish an event for the rest
(emails, loyalty points, analytics); call independent services in parallel (P046, P153)
```

**Verify:** trace in Zipkin shows a shorter critical path. **Practice:** convert one step to an event.

### P120 · Migrating a monolith without a risky big-bang rewrite (Prod · Hard · Strangler Fig)

**Symptom:** A rewrite plan has been “6 months away” for 2 years. **Root cause:** trying to replace everything at once.

```yaml
# Spring Cloud Gateway: move one route at a time to the new service
spring.cloud.gateway.routes:
  - id: invoices-new
    uri: http://invoice-service
    predicates: [ Path=/api/invoices/** ]
  - id: legacy
    uri: http://legacy-monolith
    predicates: [ Path=/** ]
```

**Verify:** traffic share to the monolith drops route by route. **Practice:** a gateway in front of an old app, moving one endpoint.

### P121 · Distributed lock lets two jobs run at once (Prod · Hard)

**Symptom:** A “run once” job ran twice; or a lock is never released after a crash. **Root cause:** a homemade Redis lock: `SETNX` without a TTL, or the lock deleted by another instance after expiry.

```java
RLock lock = redisson.getLock("lock:settlement:" + date);
if (lock.tryLock(0, 10, TimeUnit.MINUTES)) {        // wait 0, lease 10 min (auto-expires)
    try { runSettlement(date); } finally { if (lock.isHeldByCurrentThread()) lock.unlock(); }
}
// plus make the job itself idempotent — locks reduce duplicates, they don't guarantee zero
```

**Verify:** kill the instance mid-job; the lock expires and the next run works. **Practice:** 3 instances competing for the lock.

### P122 · Spring events lost when the app crashes (Prod · Medium)

**Symptom:** Some welcome emails never sent after a pod restart. **Root cause:** in-memory `ApplicationEvent` handling isn’t durable, and `@TransactionalEventListener` runs after commit in the same JVM.

```java
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)   // fine for non-critical side effects
void onUserCreated(UserCreated e) { ... }
// for must-not-lose events use the outbox (P109) or Spring Modulith's event publication registry
```

**Verify:** kill the app between commit and handling and check recovery. **Practice:** compare in-memory events vs outbox.

### P123 · Third-party SDK change breaks code everywhere (Dev · Medium · Adapter)

**Symptom:** Upgrading the SMS vendor SDK needs changes in 40 files. **Root cause:** vendor classes used directly all over the codebase.

```java
public interface SmsSender { void send(String phone, String text); }

@Component class TwilioSmsAdapter implements SmsSender {
    public void send(String phone, String text) { /* only this class knows the vendor SDK */ }
}
```

**Verify:** swapping vendors touches one class. **Practice:** two adapters (real + fake for tests).

### P124 · Add caching and metrics without touching the client (Dev · Medium · Decorator)

**Symptom:** Caching, logging and timing code is mixed into business logic. **Root cause:** cross-cutting concerns written inline.

```java
@Primary @Component
class CachingRateClient implements RateClient {
    private final RateClient delegate; private final Cache<String, Rate> cache;
    CachingRateClient(@Qualifier("httpRateClient") RateClient delegate, Cache<String, Rate> cache) { this.delegate = delegate; this.cache = cache; }
    public Rate get(String ccy) { return cache.get(ccy, delegate::get); }
}
```

**Verify:** the business class has no cache code; the hit rate is visible in metrics. **Practice:** stack a timing decorator on top too.

### P125 · New file formats need copy-paste of the import logic (Dev · Medium · Template Method + Factory)

**Symptom:** CSV, Excel and XML imports each have their own validation and saving code with different bugs. **Root cause:** a shared flow written three times.

```java
abstract class Importer {
    public final ImportResult run(InputStream in) {          // fixed steps
        List<Row> rows = parse(in);
        List<Row> valid = validator.validate(rows);
        repository.saveAll(map(valid));
        return ImportResult.of(rows.size(), valid.size());
    }
    protected abstract List<Row> parse(InputStream in);    // only this differs
}
// ImporterFactory picks CsvImporter / ExcelImporter / XmlImporter by file type
```

**Verify:** a new format is one class plus one factory entry. **Practice:** implement CSV and Excel importers.

## 7. Kafka & Messaging (P126–P140)

Practice setup: Kafka in KRaft mode in docker-compose, plus Kafka UI (or AKHQ) to see topics, partitions and consumer lag. Watch the `kafka_consumergroup_lag` metric, or run `kafka-consumer-groups.sh --describe`.

### P126 · Consumer lag keeps growing (Prod · Medium)

**Symptom:** Order emails arrive 40 minutes late; lag climbs every evening. **Root cause:** the consumer processes slower than producers publish: 1 consumer, slow per-message DB calls.

```yaml
spring.kafka.listener.concurrency: 6          # ≤ number of partitions
spring.kafka.listener.type: batch             # process in batches
spring.kafka.consumer.max-poll-records: 200
```

```java
@KafkaListener(topics = "order-events")
void onBatch(List<OrderEvent> events) { repo.saveAll(events.stream().map(mapper::toEntity).toList()); }
```

**Verify:** lag goes back to near 0 at peak. **Practice:** produce 100k events, measure drain time before/after.

### P127 · Same event processed twice (Prod · Medium)

**Symptom:** Loyalty points credited twice after a consumer restart. **Root cause:** at-least-once delivery: the message was processed, but the offset commit didn’t happen before the crash.

```java
@Transactional
public void handle(PointsEvent e) {
    if (!processedRepo.insertIfAbsent(e.eventId())) return;   // unique key on event_id
    pointsService.credit(e.userId(), e.points());
}
```

**Verify:** replaying the same message changes nothing. **Practice:** kill the consumer mid-batch, restart, check the totals.

### P128 · Events for one order arrive out of order (Prod · Medium)

**Symptom:** “Order cancelled” processed before “Order created”. **Root cause:** events sent without a key, so they spread across partitions.

```java
kafkaTemplate.send("order-events", order.getId().toString(), event);   // same key → same partition → ordered
// producer: enable.idempotence=true (default in recent clients) keeps order on retries
```

**Verify:** consumer logs show per-order order preserved. **Practice:** send 3 events per order without a key and with one.

### P129 · One bad message blocks the whole partition (Prod · Hard)

**Symptom:** Lag on partition 3 grows forever; logs repeat the same exception. **Root cause:** a poison message fails every time and the consumer keeps retrying it.

```java
@Bean DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> t) {
    var recoverer = new DeadLetterPublishingRecoverer(t);          // → order-events.DLT
    var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3));
    handler.addNotRetryableExceptions(ValidationException.class);   // don't retry bad data
    return handler;
}
```

**Verify:** the bad message lands in the DLT; the partition keeps moving; an alert fires on DLT size. **Practice:** publish a malformed event.

### P130 · Endless rebalancing (Prod · Hard)

**Symptom:** Logs full of “Revoking partitions”/“Assigned partitions”; almost no progress. **Root cause:** processing one poll takes longer than `max.poll.interval.ms` (5 min default), so Kafka thinks the consumer died.

```yaml
spring.kafka.consumer.max-poll-records: 50          # smaller batches
spring.kafka.consumer.properties.max.poll.interval.ms: 600000
spring.kafka.consumer.properties.partition.assignment.strategy: org.apache.kafka.clients.consumer.CooperativeStickyAssignor
```

**Verify:** rebalance count metric stays flat. **Practice:** add `Thread.sleep(2000)` per record with 500 records per poll.

### P131 · Messages lost during a broker restart (Prod · Hard)

**Symptom:** Some payment events never reached consumers. **Root cause:** producer with `acks=1` (leader only), plus auto-commit on the consumer before processing finished.

```yaml
spring.kafka.producer.acks: all
spring.kafka.producer.properties.enable.idempotence: true
# topic: replication.factor=3, min.insync.replicas=2
spring.kafka.consumer.enable-auto-commit: false      # Spring commits after the listener succeeds
```

**Verify:** restart a broker under load; produced count equals consumed count. **Practice:** a 3-broker cluster in docker-compose.

### P132 · Consumer crashes in a loop on bad JSON (Prod · Medium)

**Symptom:** `SerializationException` in a tight loop; the listener never gets the message. **Root cause:** deserialization fails before the listener and error handler can act.

```yaml
spring.kafka.consumer.value-deserializer: org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
spring.kafka.consumer.properties.spring.deserializer.value.delegate.class: org.springframework.kafka.support.serializer.JsonDeserializer
```

**Verify:** a bad payload goes to the DLT (with P129), the loop stops. **Practice:** produce a plain-text message to a JSON topic.

### P133 · One partition overloaded, others idle (Prod · Medium)

**Symptom:** 1 consumer at 100% CPU, 5 idle; lag only on partition 0. **Root cause:** a skewed key: most events share one key (e.g. a big merchant’s ID, or a null key).

```text
Pick a key with many distinct values that still keeps the ordering you need (e.g. orderId, not merchantId).
If one entity is truly huge: key = merchantId + "-" + (orderId % 8) and accept per-sub-key ordering.
```

**Verify:** lag spreads evenly across partitions. **Practice:** produce 90% of events with one key.

### P134 · Added consumers but throughput didn’t improve (Prod · Easy)

**Symptom:** Scaled to 12 pods, still slow; some consumers have no partitions. **Root cause:** the topic has 6 partitions, and one partition is read by only one consumer per group.

```bash
kafka-topics.sh --alter --topic order-events --partitions 12 --bootstrap-server kafka:9092
# note: changing partition count remaps keys → ordering for existing keys breaks briefly; plan it
```

**Verify:** each consumer gets partitions; throughput scales. **Practice:** 2 partitions with 4 consumers, check assignments in Kafka UI.

### P135 · RecordTooLargeException on big payloads (Prod · Medium)

**Symptom:** Invoice events with attachments fail to publish. **Root cause:** messages over \~1 MB (the default `max.message.bytes`).

```java
String key = s3.put("invoices/" + id + ".pdf", pdfBytes);        // claim-check pattern
kafkaTemplate.send("invoice-events", id, new InvoiceCreated(id, key));   // send only the reference
```

**Verify:** events stay small; consumers fetch the file only when needed. **Practice:** send a 5 MB payload, then switch to a claim check (MinIO locally).

### P136 · Retrying one failure delays all other messages (Prod · Hard)

**Symptom:** A downstream outage stops the whole topic while one message retries with backoff. **Root cause:** blocking retries on the main topic hold the partition.

```java
@RetryableTopic(attempts = "4", backoff = @Backoff(delay = 1000, multiplier = 2.0),
                exclude = ValidationException.class)
@KafkaListener(topics = "order-events")
void handle(OrderEvent e) { ... }   // failures move to order-events-retry-*, then the DLT; the main topic keeps flowing
```

**Verify:** other messages keep processing during the downstream outage. **Practice:** fail every 10th message.

### P137 · Read-process-write produces duplicates downstream (Prod · Hard)

**Symptom:** The aggregated totals topic double-counts after a restart. **Root cause:** consume → produce without transactions; the output was sent but the input offset wasn’t committed.

```yaml
spring.kafka.producer.transaction-id-prefix: totals-tx-
spring.kafka.consumer.isolation-level: read_committed
# the listener's sends + the input offsets commit atomically (exactly-once within Kafka)
```

**Verify:** a crash test shows no duplicates in the output topic. **Practice:** kill the app between send and commit.

### P138 · Consumer replays all history after a deploy (Prod · Medium)

**Symptom:** After a release, customers get emails for 3-month-old orders. **Root cause:** `group-id` was changed (or generated randomly) and `auto-offset-reset=earliest`.

```yaml
spring.kafka.consumer.group-id: notification-service      # stable, never random per deploy
spring.kafka.consumer.auto-offset-reset: latest           # choose deliberately per use case
```

**Verify:** a redeploy resumes from the committed offsets. **Practice:** change the group id and watch the replay.

### P139 · Data deleted before the consumer caught up (Prod · Hard)

**Symptom:** After a 4-day outage of the consumer, events are missing forever. **Root cause:** topic retention was 3 days, and lag wasn’t alerted on.

```bash
kafka-configs.sh --alter --entity-type topics --entity-name order-events --add-config retention.ms=1209600000  # 14 days
# + alert when lag age > 1 hour; store important events in a DB too
```

**Verify:** lag alerts fire long before retention matters. **Practice:** set retention to 5 minutes and stop the consumer.

### P140 · RabbitMQ consumer hogs messages, others idle (Prod · Medium)

**Symptom:** One instance has 5000 unacked messages; others get nothing; a crash re-queues all of them. **Root cause:** a high prefetch with slow processing, and auto-ack on.

```yaml
spring.rabbitmq.listener.simple.prefetch: 10
spring.rabbitmq.listener.simple.acknowledge-mode: auto   # Spring acks after success, requeues/rejects on error
spring.rabbitmq.listener.simple.default-requeue-rejected: false   # failed → dead-letter exchange
```

**Verify:** work spreads evenly; the unacked count per consumer stays ≤ 10. **Practice:** 3 consumers with prefetch 1000 vs 10.

## 8. Caching & Redis (P141–P150)

Practice setup: Redis in docker-compose, Spring Cache with a Redis cache manager, and `redis-cli MONITOR` (dev only) or RedisInsight to watch commands. Track the cache hit ratio as a metric. A cache without a hit-rate graph is guesswork.

### P141 · Users see the old price after an update (Prod · Easy)

**Symptom:** Admin changes a price; customers see the old one for an hour. **Root cause:** reads are cached, but the update path doesn’t evict.

```java
@Cacheable(cacheNames = "product", key = "#id")
public ProductDto get(Long id) { ... }

@CacheEvict(cacheNames = "product", key = "#cmd.id")
public void updatePrice(UpdatePrice cmd) { ... }
// and always set a TTL as a safety net
```

**Verify:** a test reads, updates, reads again and sees the new price. **Practice:** find every write path for a cached entity.

### P142 · DB spikes every time a popular key expires (Prod · Hard · Cache stampede)

**Symptom:** Every 10 minutes the DB CPU jumps and the homepage slows. **Root cause:** a hot key expires and 500 concurrent requests all miss and query the DB at once.

```java
@Cacheable(cacheNames = "homepage", key = "'v1'", sync = true)   // only one thread loads per key per instance
public HomePage load() { ... }
// across many pods: refresh ahead of expiry with a scheduled job, or a short Redis lock around the load
```

**Verify:** DB query count at expiry stays at \~1 per pod. **Practice:** k6 at 300 rps with a 10 s TTL.

### P143 · Requests for IDs that don’t exist hammer the DB (Prod · Medium · Cache penetration)

**Symptom:** A bot hits `/products/99999999` with random IDs; every request reaches the DB. **Root cause:** “not found” results aren’t cached.

```java
// cache the miss briefly (Spring caches null if cache-null-values=true, the default for Redis)
spring.cache.redis.cache-null-values: true
// plus: validate the ID format, rate-limit, or keep a Bloom filter of existing IDs
```

**Verify:** repeated unknown IDs don’t reach the DB. **Practice:** random-ID load test.

### P144 · Many keys expire together and the DB falls over (Prod · Medium · Cache avalanche)

**Symptom:** After a nightly cache warm-up, everything expires at exactly 01:00 and the DB is flooded. **Root cause:** all keys were set at the same moment with the same TTL.

```java
Duration ttl = Duration.ofMinutes(60).plusSeconds(ThreadLocalRandom.current().nextInt(0, 600)); // add jitter
redis.opsForValue().set(key, value, ttl);
```

**Verify:** expiry is spread over 10 minutes; no DB spike. **Practice:** warm 50k keys, graph DB QPS at expiry.

### P145 · Pods show different data (Prod · Medium)

**Symptom:** Refreshing the page flips between old and new values. **Root cause:** each pod has its own local Caffeine cache; an evict happens only on the pod that handled the update.

```java
// Option 1: shared Redis cache for this data
// Option 2: keep local cache, broadcast evictions
redisTemplate.convertAndSend("cache-evict", "product:" + id);
// each pod subscribes and evicts its local entry
```

**Verify:** 3 pods all show the update within a second. **Practice:** run 3 instances behind Nginx round-robin.

### P146 · Redis runs out of memory (Prod · Hard)

**Symptom:** `OOM command not allowed when used memory > 'maxmemory'`, and writes fail. **Root cause:** keys without TTL, and an eviction policy of `noeviction`.

```bash
CONFIG SET maxmemory-policy allkeys-lru    # for pure cache use
redis-cli --bigkeys                          # find the biggest offenders
redis-cli INFO memory
# every cache key gets a TTL; don't mix the cache and critical data in one Redis
```

**Verify:** memory stays under the limit; evictions show in INFO stats. **Practice:** set maxmemory 50mb and fill it.

### P147 · Cache breaks after a deploy (Prod · Medium)

**Symptom:** After a release, `SerializationException` / `ClassCastException` from the cache. **Root cause:** cached Java-serialized objects (or entities with Hibernate proxies) from the old class version.

```java
@Bean RedisCacheConfiguration cacheConfig() {
    return RedisCacheConfiguration.defaultCacheConfig()
        .entryTtl(Duration.ofMinutes(30))
        .prefixCacheNameWith("v3:")                          // bump on incompatible DTO changes
        .serializeValuesWith(SerializationPair.fromSerializer(new GenericJackson2JsonRedisSerializer()));
}
// cache DTOs, never JPA entities
```

**Verify:** a deploy with a changed DTO causes no errors. **Practice:** cache an object, rename a field, redeploy.

### P148 · Redis freezes for seconds in production (Prod · Hard)

**Symptom:** All Redis calls time out briefly; latency spikes across services. **Root cause:** someone ran `KEYS user:*` on a big Redis. It’s O(n) and Redis is single-threaded.

```java
ScanOptions opts = ScanOptions.scanOptions().match("user:*").count(500).build();
try (Cursor<String> c = redisTemplate.scan(opts)) { c.forEachRemaining(keys::add); }
// rename/disable KEYS and FLUSHALL in production config (rename-command)
```

**Verify:** SLOWLOG shows no long commands. **Practice:** load 2M keys, compare KEYS vs SCAN.

### P149 · One huge or very hot key slows Redis (Prod · Hard)

**Symptom:** One Redis node is at 100% CPU while others are idle; a cached list of 500k items. **Root cause:** a big key (huge value) or hot key (every request reads it).

```text
Big key: split into smaller keys (e.g. per page or per category), or store as a hash and fetch only fields needed.
Hot key: add a short local cache (Caffeine, 5–10 s) in front of Redis, or replicate the key with suffixes (key#1..#5).
```

**Verify:** per-node CPU evens out; `--bigkeys` is clean. **Practice:** cache a 20 MB list and load test.

### P150 · @Cacheable returns the wrong data or never caches (Dev · Medium)

**Symptom:** Method A returns method B’s cached result, or the cache never hits. **Root cause:** two methods share a cache name with the same default key (the params), or the call is a self-invocation that skips the proxy.

```java
@Cacheable(cacheNames = "customerById", key = "#id")
public CustomerDto byId(Long id) {...}
@Cacheable(cacheNames = "customerOrdersCount", key = "#id")
public long ordersCount(Long id) {...}
// and call cached methods from another bean (no this.method())
```

**Verify:** cache hit/miss metrics per cache name. **Practice:** reproduce the shared-name collision.

## 9. High Load & Performance (P151–P165)

The rule for all of these: measure first, change one thing, measure again. Use k6 for load, Grafana for p50/p95/p99 and error rate, async-profiler or JFR for CPU, and traces for where time goes.

### P151 · “The API is slow” and nobody knows where (Prod · Medium)

**Symptom:** p95 1.8 s; everyone guesses (DB? network? GC?). **Root cause:** no visibility into where request time is spent.

```bash
# 1. trace one slow request end to end (Zipkin/Tempo): DB vs downstream vs own code
# 2. CPU flame graph of the running JVM
./asprof -d 30 -e cpu -f /tmp/cpu.html <pid>      # async-profiler
# 3. or JFR: jcmd <pid> JFR.start duration=60s filename=rec.jfr → open in JDK Mission Control
```

**Verify:** you can name the top 3 time consumers with numbers. **Practice:** profile your P001–P006 broken versions and find each hotspot.

### P152 · Requests queue up though CPU is low (Prod · Hard)

**Symptom:** Latency climbs with load; CPU only 30%; `tomcat_threads_busy` at max. **Root cause:** all 200 request threads are blocked waiting on I/O (DB, HTTP).

```yaml
# first fix slow I/O (indexes, timeouts); then either
server.tomcat.threads.max: 400          # careful: more DB connections needed too
spring.threads.virtual.enabled: true    # Java 21 + Boot 3.2: cheap threads for blocking I/O
```

**Verify:** throughput at the same latency goes up in k6. **Practice:** an endpoint sleeping 200 ms, 1000 virtual users.

### P153 · Aggregator API calls 4 services one after another (Prod · Medium)

**Symptom:** The dashboard takes 1.2 s, the sum of 4 × 300 ms. **Root cause:** independent calls made sequentially.

```java
try (var scope = Executors.newVirtualThreadPerTaskExecutor()) {
    var profile = scope.submit(() -> profileClient.get(id));
    var orders  = scope.submit(() -> orderClient.recent(id));
    var wallet  = scope.submit(() -> walletClient.balance(id));
    var offers  = scope.submit(() -> offerClient.forUser(id));
    return new Dashboard(profile.get(), orders.get(), wallet.get(), offers.get());
}   // ~300 ms total; add timeouts + fallbacks per call
```

**Verify:** the trace shows 4 parallel spans. **Practice:** 4 WireMock stubs with a 300 ms delay.

### P154 · Responses are huge and slow on mobile (Prod · Easy)

**Symptom:** The list API returns 3 MB of JSON; slow on 4G. **Root cause:** no compression and too many fields.

```yaml
server.compression.enabled: true
server.compression.mime-types: application/json
server.compression.min-response-size: 2KB
# + slim list DTOs (id, name, price), details only on the detail endpoint
```

**Verify:** Chrome DevTools shows transfer size ↓ 80–90%. **Practice:** compare sizes with and without gzip.

### P155 · “Generate invoice” API times out (Prod · Medium)

**Symptom:** The request takes 40 s and the gateway cuts it at 30 s. **Root cause:** heavy work (PDF generation, sending emails) done inside the HTTP request.

```java
@PostMapping("/invoices/{id}/pdf")
public ResponseEntity<JobRef> generate(@PathVariable Long id) {
    String jobId = jobs.submit(new InvoicePdfJob(id));        // queue (Kafka/Rabbit/DB job table)
    return ResponseEntity.accepted().body(new JobRef(jobId, "/jobs/" + jobId));
}
// client polls GET /jobs/{id} or gets a WebSocket/SSE notification with the download link
```

**Verify:** the API answers in <100 ms; the job completes in the background. **Practice:** build the job table + poller.

### P156 · Sale-day traffic spike kills the site before autoscaling helps (Prod · Hard)

**Symptom:** The 10x spike at 12:00 overwhelms pods; HPA reacts at 12:03. **Root cause:** autoscaling is reactive, and new pods need \~60 s to start.

```text
Pre-scale before known events (scheduled scaling / KEDA cron), warm the caches,
put a queue in front of heavy writes (orders accepted → processed at a steady rate),
shed non-critical features (recommendations off), rate-limit per user, waiting room for checkout.
```

**Verify:** a k6 spike test (0 → 10x in 30 s) keeps the error rate under 1%. **Practice:** k6 `ramping-arrival-rate` spike scenario.

### P157 · One client floods the API (Prod · Medium)

**Symptom:** A partner’s buggy script sends 2000 rps and other users suffer. **Root cause:** no per-client rate limit.

```java
Bucket bucket = buckets.computeIfAbsent(apiKey, k -> Bucket.builder()
    .addLimit(Bandwidth.builder().capacity(100).refillGreedy(100, Duration.ofMinutes(1)).build()).build());
if (!bucket.tryConsume(1)) { response.setStatus(429); response.setHeader("Retry-After", "60"); return; }
// in a cluster: Bucket4j with Redis, or the gateway's RequestRateLimiter
```

**Verify:** that client gets 429s; others are unaffected. **Practice:** two k6 scenarios: abusive and normal.

### P158 · Logging slows the app under load (Prod · Medium)

**Symptom:** p99 drops a lot when logging is turned down. **Root cause:** synchronous file/console appenders with DEBUG logs in hot paths, and the disk or stdout is the bottleneck.

```xml
<appender name="ASYNC" class="ch.qos.logback.classic.AsyncAppender">
  <queueSize>8192</queueSize><discardingThreshold>0</discardingThreshold><neverBlock>true</neverBlock>
  <appender-ref ref="CONSOLE"/>
</appender>
```

**Verify:** latency under load with logging matches without it. **Practice:** log 10 lines per request at 1000 rps.

### P159 · Month-end reports slow down the whole app (Prod · Hard)

**Symptom:** Every month-end, checkout gets slow. **Root cause:** heavy aggregate queries run on the same primary DB that serves transactions.

```sql
-- precompute daily, read the summary instead of scanning raw orders
CREATE MATERIALIZED VIEW daily_sales AS
SELECT date_trunc('day', created_at) d, merchant_id, SUM(total) total, COUNT(*) cnt
FROM orders GROUP BY 1, 2;
-- REFRESH MATERIALIZED VIEW CONCURRENTLY daily_sales;  (needs a unique index) — run nightly
```

**Verify:** report queries move to the replica/summary; the primary’s CPU stays flat. **Practice:** 5M orders, compare the report time.

### P160 · One row updated by every request (Prod · Hard · Hot row)

**Symptom:** Product view counter updates cause lock waits and slow page loads. **Root cause:** `UPDATE product SET views = views + 1` on every view: all requests fight for one row lock.

```java
redis.opsForValue().increment("views:" + productId);          // fast, in memory
@Scheduled(fixedDelay = 60000)
void flush() { /* read & reset counters, then one batched UPDATE per product */ }
```

**Verify:** lock waits disappear (`pg_locks`, `pg_stat_activity`). **Practice:** 500 rps on one product.

### P161 · One request asks for 100,000 rows (Prod · Medium)

**Symptom:** A single call with `?size=100000` spikes memory and DB load. **Root cause:** page size isn’t capped.

```yaml
spring.data.web.pageable.max-page-size: 100
spring.data.web.pageable.default-page-size: 20
```

**Verify:** `size=100000` returns at most 100 rows. **Practice:** try it before and after.

### P162 · App servers busy serving images and JS (Prod · Easy)

**Symptom:** Pods use CPU and bandwidth on static files. **Root cause:** the Angular build and product images are served by Spring Boot.

```text
Angular dist → S3/Blob + CloudFront/CDN with long cache headers for hashed files;
images → object storage + CDN (+ resizing at the edge); the API serves only JSON
```

**Verify:** app request count drops; CDN hit rate > 90%. **Practice:** host the Angular build on Nginx/MinIO instead of the jar.

### P163 · Load test passed, production still fell over (Prod · Hard)

**Symptom:** 2000 rps passed in perf, but prod died at 800 rps. **Root cause:** an unrealistic test: tiny DB, cached same-ID requests, a closed model (users wait for responses, so the load drops when the system slows).

```javascript
// k6: open model — arrivals don't slow down when the system does
export const options = { scenarios: { load: { executor: 'constant-arrival-rate', rate: 800, timeUnit: '1s',
  duration: '15m', preAllocatedVUs: 500 } } };
// + prod-like data volume, random IDs from a real distribution, same pod limits as prod
```

**Verify:** perf results now predict the prod breaking point. **Practice:** compare closed vs open models on the same app.

### P164 · Threads waiting for DB connections (Prod · Hard)

**Symptom:** `hikaricp_connections_pending` > 0, timeouts, while the DB itself is not busy. **Root cause:** connections held too long: long transactions, external calls inside a transaction (P074), open-in-view.

```yaml
spring.jpa.open-in-view: false
spring.datasource.hikari.maximum-pool-size: 20
spring.datasource.hikari.connection-timeout: 3000      # fail fast instead of hanging 30 s
# measure: hikaricp_connections_usage_seconds (how long each connection is held)
```

**Verify:** usage time per connection drops; pending stays at 0. **Practice:** add `sleep` inside @Transactional and watch the pool.

### P165 · New HTTPS connection for every outbound call (Prod · Medium)

**Symptom:** Outbound calls take 150 ms+ even for a 5 ms endpoint; CPU spent on TLS. **Root cause:** a new HTTP client per call, so a new TCP + TLS handshake every time and no keep-alive.

```java
@Bean RestClient partnerClient(RestClient.Builder b) { return b.baseUrl(partnerUrl).build(); } // one shared client
// with a pooled connection manager (P104); never `new RestTemplate()` inside a method
```

**Verify:** the connection count to the partner stays small; latency drops. **Practice:** compare `new RestTemplate()` per call vs a shared bean.

## 10. Security Incidents (P166–P175)

Practise these only on your own local apps. OWASP ZAP, Burp Suite Community and OWASP Dependency-Check are free and good enough to find and confirm each issue.

### P166 · Users can see other users’ orders (Prod · Hard · IDOR)

**Symptom:** Changing `/api/orders/1001` to `/1002` shows someone else’s order. **Root cause:** the API checks that the user is logged in, but not that they own the record.

```java
@GetMapping("/orders/{id}")
public OrderDto get(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
    return repo.findByIdAndCustomerId(id, jwt.getSubject())       // ownership in the query
               .map(mapper::toDto).orElseThrow(() -> new NotFoundException(id)); // 404, not 403: don't reveal it exists
}
```

**Verify:** an automated test where user A requests user B’s order gets 404. **Practice:** add this test for every “by id” endpoint.

### P167 · SQL injection through a sort parameter (Prod · Hard)

**Symptom:** A pentest dumps the users table via `?sort=name;--`. **Root cause:** the column name was concatenated into native SQL (column names can’t be bind parameters).

```java
private static final Map<String, String> SORTABLE = Map.of("name", "c.name", "created", "c.created_at");
String column = SORTABLE.getOrDefault(sortParam, "c.created_at");     // allow-list
String sql = "SELECT ... FROM customer c WHERE c.city = :city ORDER BY " + column;
// values always via :params / PreparedStatement
```

**Verify:** sqlmap / ZAP finds nothing; unknown sort values fall back to the default. **Practice:** build the vulnerable version and exploit it locally.

### P168 · Tokens stolen through an XSS bug (Prod · Hard)

**Symptom:** Accounts taken over after a comment with a `<script>` was posted. **Root cause:** a JWT in localStorage plus an XSS hole (`[innerHTML]` with `bypassSecurityTrustHtml`).

```text
1. Remove bypassSecurityTrust* on user content; let Angular sanitize (or DOMPurify).
2. Refresh token in an HttpOnly, Secure, SameSite=Strict cookie; access token in memory, short-lived.
3. Add a Content-Security-Policy header: script-src 'self'.
```

**Verify:** the injected script doesn’t run, and even if it did, it can’t read the refresh token. **Practice:** create the XSS in a demo app and fix it.

### P169 · Forged JWTs accepted (Prod · Hard)

**Symptom:** A tester edits the role inside a JWT and gets admin access. **Root cause:** a homemade JWT filter decodes the token but doesn’t verify the signature/issuer/expiry (or accepts `alg: none`).

```yaml
spring.security.oauth2.resourceserver.jwt.issuer-uri: https://auth.example.com/realms/app
# Spring validates signature (JWKS), exp, nbf, iss; also check audience; keep access tokens 5–15 min
```

**Verify:** a tampered token returns 401. **Practice:** edit a token on jwt.io and send it.

### P170 · Login brute-forced (Prod · Medium)

**Symptom:** Thousands of failed logins per minute from a few IPs; some accounts compromised. **Root cause:** no rate limit or lockout, and the error message reveals whether the user exists.

```text
Rate limit /auth/login per IP and per username (e.g. 5/min) → 429;
progressive delay or temporary lock after N failures; CAPTCHA after 3;
same message for wrong user or wrong password: "Invalid username or password"; alert on spikes
```

**Verify:** a scripted attack is throttled within seconds. **Practice:** a k6 script trying 1000 passwords.

### P171 · Card numbers and passwords in the logs (Prod · Hard)

**Symptom:** An audit finds full PAN, OTPs and passwords in Kibana. **Root cause:** full request bodies logged, and DTO `toString()` includes every field.

```java
public record CardRequest(String holder, @JsonProperty(access = WRITE_ONLY) String pan, String expiry) {
    @Override public String toString() { return "CardRequest[holder=%s, pan=****%s]".formatted(holder, pan.substring(pan.length() - 4)); }
}
// + a Logback masking pattern for card/Aadhaar/phone formats as a safety net
```

**Verify:** a log scan for 16-digit numbers finds nothing. **Practice:** grep your own logs after a test run.

### P172 · Critical CVE in a dependency (Prod · Medium)

**Symptom:** A Log4Shell-style alert: “Are we affected?” and nobody knows. **Root cause:** no dependency inventory or scanning.

```xml
<plugin>
  <groupId>org.owasp</groupId><artifactId>dependency-check-maven</artifactId>
  <configuration><failBuildOnCVSS>7</failBuildOnCVSS></configuration>
</plugin>
<!-- + Dependabot/Renovate PRs, Trivy scan on Docker images, SBOM (CycloneDX) per build -->
```

**Verify:** you can list affected services in minutes from the SBOMs. **Practice:** add an old vulnerable library and watch the build fail.

### P173 · “Import image from URL” reaches internal systems (Prod · Hard · SSRF)

**Symptom:** A tester makes the server fetch `http://169.254.169.254/` (cloud metadata) and gets credentials. **Root cause:** the server fetches any URL the user gives.

```java
URI uri = URI.create(input);
if (!"https".equals(uri.getScheme())) throw new BadRequestException("https only");
InetAddress addr = InetAddress.getByName(uri.getHost());
if (addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress() || addr.isAnyLocalAddress())
    throw new BadRequestException("Address not allowed");
// better: allow-list of domains; disable redirects; fetch via an egress proxy; IMDSv2 on AWS
```

**Verify:** internal and metadata URLs are rejected. **Practice:** try `localhost:8081/actuator` through your own feature.

### P174 · File download exposes server files (Prod · Hard · Path traversal)

**Symptom:** `/download?file=../../etc/passwd` returns the file. **Root cause:** user input joined straight into a file path.

```java
Path base = Paths.get("/data/uploads").toAbsolutePath().normalize();
Path target = base.resolve(fileName).normalize();
if (!target.startsWith(base)) throw new BadRequestException("Invalid file");
// better: look files up by an ID in the DB, never by a user-supplied path
```

**Verify:** traversal attempts return 400. **Practice:** exploit the naive version locally.

### P175 · Passwords stored with MD5 (Prod · Hard)

**Symptom:** A DB backup leak; the hashes are cracked within hours. **Root cause:** a fast, unsalted hash (MD5/SHA-1).

```java
@Bean PasswordEncoder passwordEncoder() {
    return PasswordEncoderFactories.createDelegatingPasswordEncoder();   // bcrypt by default, stores {bcrypt} prefix
}
// migrate: on successful login, if the hash is legacy ({MD5}), re-hash with bcrypt and save
```

**Verify:** no legacy hashes left after the migration window; force a reset for the rest. **Practice:** implement the upgrade-on-login flow.

## 11. Docker & Kubernetes (P176–P190)

Practice locally with Docker Desktop plus kind or minikube. `kubectl describe pod`, `kubectl logs --previous` and `kubectl get events --sort-by=.lastTimestamp` solve most of these.

### P176 · 1.2 GB image, slow deploys (Dev · Easy)

**Symptom:** Image pushes take minutes; nodes fill their disks. **Root cause:** a single-stage build with the full JDK, Maven and source code in the final image.

```dockerfile
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q package -DskipTests && java -Djarmode=tools -jar target/app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/extracted/dependencies/ ./
COPY --from=build /app/extracted/spring-boot-loader/ ./
COPY --from=build /app/extracted/snapshot-dependencies/ ./
COPY --from=build /app/extracted/application/ ./
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
```

**Verify:** `docker images` shows \~200 MB. **Practice:** compare sizes and push times.

### P177 · Every build downloads all dependencies again (Dev · Easy)

**Symptom:** CI Docker builds take 8 minutes even for a one-line change. **Root cause:** `COPY . .` before `mvn package` invalidates the layer cache whenever any file changes.

```dockerfile
COPY pom.xml .                      # changes rarely → cached layer
RUN mvn -q dependency:go-offline
COPY src ./src                      # changes often
# + BuildKit cache mount: RUN --mount=type=cache,target=/root/.m2 mvn package
```

**Verify:** the second build after a code change takes seconds for the dependency step. **Practice:** time two builds.

### P178 · Container runs as root (Prod · Medium · Security)

**Symptom:** A security scan flags every image; the cluster policy blocks the deploy. **Root cause:** no `USER` in the Dockerfile, so the process runs as root.

```dockerfile
RUN addgroup -S app && adduser -S app -G app
USER app
```

```yaml
securityContext: { runAsNonRoot: true, readOnlyRootFilesystem: true, allowPrivilegeEscalation: false }
```

**Verify:** `docker exec <id> whoami` prints `app`. **Practice:** add the securityContext and fix whatever then fails to write (use /tmp emptyDir).

### P179 · Works locally, can’t reach the DB in Docker (Dev · Easy)

**Symptom:** `Connection refused: localhost:5432` inside the container. **Root cause:** inside a container, `localhost` is the container itself.

```yaml
# docker-compose: use the service name
SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/app
# DB running on the host machine: host.docker.internal
```

**Verify:** the app container connects. **Practice:** break it and fix it with compose service names.

### P180 · App starts before the DB is ready and crashes (Dev · Easy)

**Symptom:** `docker compose up` fails the first time and works the second. **Root cause:** `depends_on` waits for the container to start, not for Postgres to accept connections.

```yaml
postgres:
  healthcheck: { test: ["CMD-SHELL", "pg_isready -U app"], interval: 5s, retries: 10 }
app:
  depends_on:
    postgres: { condition: service_healthy }
```

**Verify:** a clean `up` works every time. **Practice:** reproduce with a cold Postgres volume.

### P181 · Secrets baked into the image (Prod · Hard · Security)

**Symptom:** Someone pulls the public image and finds the DB password with `docker history`. **Root cause:** `ENV DB_PASSWORD=...` in the Dockerfile, or a `.env` file copied in.

```text
.dockerignore: .env, *.pem, .git, target/
Secrets at runtime only: K8s Secret / external secrets operator / cloud secret manager.
Build-time secrets (private repos): RUN --mount=type=secret,id=npmrc ...
```

**Verify:** `docker history --no-trunc` and a Trivy secret scan are clean. **Practice:** bake a fake secret in and find it.

### P182 · Pod stuck in CrashLoopBackOff on startup (Prod · Medium)

**Symptom:** The pod restarts forever; logs show it was still starting when it got killed. **Root cause:** the liveness probe starts checking before a slow Spring Boot app is up.

```yaml
startupProbe:
  httpGet: { path: /actuator/health/liveness, port: 8080 }
  periodSeconds: 5
  failureThreshold: 30          # up to 150 s to start
livenessProbe:
  httpGet: { path: /actuator/health/liveness, port: 8080 }
  periodSeconds: 10
```

**Verify:** `kubectl describe pod` shows no liveness kills during startup. **Practice:** add a 60 s startup delay.

### P183 · Slow responses though CPU usage looks low (Prod · Hard)

**Symptom:** Latency spikes; the pod shows \~40% CPU; `container_cpu_cfs_throttled_seconds_total` is rising. **Root cause:** a tight CPU limit throttles the JVM (GC and JIT threads burst over the limit).

```yaml
resources:
  requests: { cpu: "1", memory: "1Gi" }
  limits:   { memory: "1Gi" }            # many teams drop the CPU limit, or set it well above the request
# JVM sees limits; tune -XX:ActiveProcessorCount if needed
```

**Verify:** throttling metric near zero; p99 improves. **Practice:** set `limits.cpu: 250m` and load test.

### P184 · Pods evicted or crowding one node (Prod · Medium)

**Symptom:** Random pod evictions; one node is overloaded while others are idle. **Root cause:** no resource requests, so the scheduler can’t place pods sensibly.

```yaml
resources:
  requests: { cpu: "500m", memory: "768Mi" }   # based on observed usage (p95) + headroom
  limits:   { memory: "768Mi" }
# + PodDisruptionBudget and topologySpreadConstraints across nodes/zones
```

**Verify:** no evictions; pods spread across nodes. **Practice:** deploy 10 replicas without requests in kind.

### P185 · Prod is running a different version than expected (Prod · Medium)

**Symptom:** A fix “deployed” but the bug is still there on some pods. **Root cause:** the `:latest` tag: nodes have different cached images, and rollbacks are impossible to track.

```yaml
image: registry.example.com/order-service:1.14.2-3f9c2ab     # version + git SHA, immutable
imagePullPolicy: IfNotPresent
```

**Verify:** `/actuator/info` shows the same git SHA on every pod. **Practice:** add build info (`springBoot { buildInfo() }` / `build-info` goal) and git.properties.

### P186 · Logs disappear when the pod restarts (Prod · Medium)

**Symptom:** After a crash there are no logs to investigate. **Root cause:** the app writes to a file inside the container, which is lost on restart, and nothing ships it.

```yaml
# log to stdout only (Spring Boot default); cluster agent (Fluent Bit / Promtail) ships to Elasticsearch/Loki
logging.file.name:        # leave unset in containers
```

**Verify:** logs from a killed pod are searchable centrally. **Practice:** kind + Loki + Grafana via Helm.

### P187 · Deploy hangs while 6 replicas run the migration (Prod · Hard)

**Symptom:** All new pods block on startup during a long Flyway migration, and readiness fails. **Root cause:** each replica runs migrations at startup; one holds the lock, the rest wait, and probes time out.

```yaml
# Run migrations once, before the rollout: a Kubernetes Job (or Helm pre-upgrade hook) with flyway migrate
spring.flyway.enabled: false     # in the app pods
```

**Verify:** the rollout starts only after the migration Job completes. **Practice:** a Helm chart with a pre-upgrade hook Job.

### P188 · Service has no endpoints, requests fail (Dev · Easy)

**Symptom:** `curl order-service:8080` times out; `kubectl get endpoints order-service` is empty. **Root cause:** the Service selector labels don’t match the pod labels (or `targetPort` is wrong).

```yaml
# Service
selector: { app: order-service }
ports: [ { port: 8080, targetPort: 8080 } ]
# Deployment template
metadata: { labels: { app: order-service } }
```

**Verify:** endpoints list the pod IPs. **Practice:** introduce a label typo and debug it.

### P189 · Config change in a ConfigMap has no effect (Prod · Easy)

**Symptom:** The ConfigMap was updated, but the app still uses old values. **Root cause:** env vars from a ConfigMap are read only at pod start.

```yaml
# Helm: roll pods automatically when config changes
spec.template.metadata.annotations:
  checksum/config: {{ include (print $.Template.BasePath "/configmap.yaml") . | sha256sum }}
# or manually: kubectl rollout restart deployment/order-service
```

**Verify:** the new value shows in `/actuator/env` after rollout. **Practice:** change a property and observe.

### P190 · HPA never scales up (Prod · Medium)

**Symptom:** CPU at 90%, still 2 replicas; `kubectl get hpa` shows `<unknown>/70%`. **Root cause:** metrics-server isn’t installed, or pods have no CPU requests (utilisation is a percentage of the request).

```yaml
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
spec:
  scaleTargetRef: { apiVersion: apps/v1, kind: Deployment, name: order-service }
  minReplicas: 2
  maxReplicas: 10
  metrics: [ { type: Resource, resource: { name: cpu, target: { type: Utilization, averageUtilization: 70 } } } ]
```

**Verify:** a k6 load makes replicas grow and shrink back. **Practice:** install metrics-server in kind and load test.

## 12. Angular / Frontend in Production (P191–P200)

Practice in one Angular app (latest version, standalone components) against your Spring Boot API. Use Chrome DevTools (Performance, Memory, Network), Angular DevTools (profiler), Lighthouse, and `ng build --stats-json` with a bundle analyzer.

### P191 · App gets slower the longer it’s open (Prod · Medium)

**Symptom:** After an hour of use, typing lags and memory is at 1 GB. **Root cause:** subscriptions to `valueChanges`, router events or intervals are never unsubscribed, so destroyed components stay alive.

```ts
export class OrderFilterComponent {
  private destroyRef = inject(DestroyRef);
  constructor() {
    this.form.valueChanges.pipe(debounceTime(300), takeUntilDestroyed(this.destroyRef))
      .subscribe(v => this.store.setFilter(v));
  }
}
// or prefer the async pipe / toSignal(), which clean up automatically
```

**Verify:** heap snapshots after 20 navigations show no growing component instances. **Practice:** navigate back and forth 50 times and compare snapshots.

### P192 · Table with 10,000 rows freezes the page (Prod · Medium)

**Symptom:** The orders screen takes 6 s to render and scrolling stutters. **Root cause:** every row is in the DOM and gets recreated on each refresh.

```html
<cdk-virtual-scroll-viewport itemSize="48" class="h-[600px]">
  <div *cdkVirtualFor="let o of orders(); trackBy: trackById">{{ o.id }} – {{ o.total | currency:'INR' }}</div>
</cdk-virtual-scroll-viewport>
<!-- best: server-side pagination; with @for always use track o.id -->
```

**Verify:** the Performance tab shows render time under 100 ms; DOM nodes stay \~50 rows. **Practice:** render 10k mock rows both ways.

### P193 · CPU busy on a simple screen (Prod · Medium)

**Symptom:** Angular DevTools shows change detection taking 40 ms on every mouse move. **Root cause:** default change detection on a big tree, plus method calls in templates (`{{ calculateTotal() }}`) that run on every cycle.

```ts
@Component({ changeDetection: ChangeDetectionStrategy.OnPush, /* ... */ })
export class CartComponent {
  items = input.required<CartItem[]>();
  total = computed(() => this.items().reduce((s, i) => s + i.price * i.qty, 0));   // memoised
}
// template: {{ total() | currency:'INR' }}
```

**Verify:** the Angular DevTools profiler shows far fewer and shorter cycles. **Practice:** profile the same screen before/after.

### P194 · First load takes 8 s on mobile (Prod · Medium)

**Symptom:** Lighthouse performance score 35; main bundle 4 MB. **Root cause:** everything is in the initial bundle: admin module, charts library, moment.js locales.

```ts
export const routes: Routes = [
  { path: 'admin', loadChildren: () => import('./admin/admin.routes').then(m => m.ADMIN_ROUTES) },
  { path: 'reports', loadComponent: () => import('./reports/reports.component').then(m => m.ReportsComponent) },
];
// heavy widgets in templates: @defer (on viewport) { <app-sales-chart /> } @placeholder { <div class="skeleton"></div> }
// angular.json budgets: "maximumError": "1mb" for initial
```

**Verify:** initial bundle < 500 KB; Lighthouse > 85. **Practice:** analyse the stats file, then cut the bundle.

### P195 · Refreshing a deep link gives 404 (Prod · Easy)

**Symptom:** `/orders/42` works when clicking through, but refresh gives 404 from Nginx/S3. **Root cause:** the server looks for a real file at that path; Angular routes exist only in the browser.

```nginx
location / {
  try_files $uri $uri/ /index.html;
}
# S3 + CloudFront: custom error response 403/404 → /index.html with 200
```

**Verify:** refreshing any route works. **Practice:** serve the build with Nginx in Docker.

### P196 · After a deploy, users see a blank page or chunk errors (Prod · Hard)

**Symptom:** “Loading chunk 123 failed” for users who had the app open; some see an old version for days. **Root cause:** `index.html` is cached, so it points to old hashed files that were deleted in the new deploy.

```text
Cache-Control: index.html → no-cache; hashed *.js/*.css → public, max-age=31536000, immutable
Keep the previous release's assets for a few days after deploying.
In-app: catch chunk-load errors and reload once; with a service worker use SwUpdate.versionUpdates to prompt a refresh.
```

**Verify:** a user with the old tab open gets a clean reload, not a blank page. **Practice:** deploy twice while a tab stays open.

### P197 · Search shows results for an older query (Prod · Medium)

**Symptom:** Type “lap” then “laptop”: the “lap” results appear last because that response was slower. **Root cause:** every keystroke fires a request, and responses arrive out of order.

```ts
results = toSignal(this.searchCtrl.valueChanges.pipe(
  debounceTime(300),
  map(v => (v ?? '').trim()),
  distinctUntilChanged(),
  filter(v => v.length >= 2),
  switchMap(term => this.api.search(term).pipe(catchError(() => of([]))))   // cancels the older request
), { initialValue: [] });
```

**Verify:** the Network tab shows cancelled older requests; results always match the input. **Practice:** add a random delay to the API and test.

### P198 · Five refresh-token calls at once, then logout (Prod · Hard)

**Symptom:** When the access token expires, the dashboard’s 5 parallel calls each trigger a refresh; the refresh token rotates and 4 calls fail, logging the user out. **Root cause:** an interceptor without refresh coordination.

```ts
let refresh$: Observable<string> | null = null;
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  return next(withToken(req, auth.token())).pipe(catchError(err => {
    if (err.status !== 401 || req.url.includes('/auth/refresh')) return throwError(() => err);
    refresh$ ??= auth.refresh().pipe(finalize(() => (refresh$ = null)), shareReplay(1));   // one refresh shared by all
    return refresh$.pipe(switchMap(t => next(withToken(req, t))));
  }));
};
```

**Verify:** the Network tab shows exactly one refresh call; all 5 requests succeed. **Practice:** set the token expiry to 30 s and open the dashboard.

### P199 · ExpressionChangedAfterItHasBeenCheckedError (Dev · Medium)

**Symptom:** A console error in dev; values flicker in prod. **Root cause:** a child or a lifecycle hook (e.g. `ngAfterViewInit`) changes a value the parent already rendered in the same cycle.

```ts
// move the state change earlier (ngOnInit / constructor), or derive it:
isEmpty = computed(() => this.items().length === 0);
// a shared service + signal instead of a child writing to the parent's field during render
```

**Verify:** no error in dev mode. **Practice:** set a parent property from a child’s ngAfterViewInit to reproduce.

### P200 · Save clicked twice creates two records (Prod · Easy)

**Symptom:** Duplicate orders from impatient double-clicks on slow networks. **Root cause:** each click sends a POST; the button stays active while saving.

```ts
private save$ = new Subject<OrderForm>();
constructor() {
  this.save$.pipe(
    exhaustMap(form => this.api.create(form).pipe(finalize(() => this.saving.set(false)))),  // ignore clicks while busy
    takeUntilDestroyed()
  ).subscribe(o => this.router.navigate(['/orders', o.id]));
}
onSave() { this.saving.set(true); this.save$.next(this.form.getRawValue()); }
// template: <button [disabled]="saving()">Save</button>   + backend idempotency key (P098)
```

**Verify:** rapid double-clicks create one record (Network tab shows one POST). **Practice:** throttle the network to Slow 3G and click fast.

---

All 200 problems are above. Work through them in section order, one branch per problem, and log each one in the practice tracker with your before/after numbers.
