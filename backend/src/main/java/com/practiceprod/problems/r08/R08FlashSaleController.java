package com.practiceprod.problems.r08;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R08 · A flash sale oversells. 10 items in stock, 200 buyers, 20 at the same time.
 * Broken: read the stock, check it, write stock - 1 (lost updates between read and write).
 * Fixed: check and decrement in one atomic Lua script in Redis, then record the sale.
 */
@RestController
@RequestMapping("/api/problems/r08")
public class R08FlashSaleController {

    static final int STOCK = 10;
    static final int BUYERS = 200;
    static final long PAYMENT_CHECK_MILLIS = 5;

    static final RedisScript<Long> TAKE_ONE = RedisScript.of("""
            local s = tonumber(redis.call('GET', KEYS[1]) or '0')
            if s < tonumber(ARGV[1]) then return -1 end
            return redis.call('DECRBY', KEYS[1], ARGV[1])
            """, Long.class);

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R08FlashSaleController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String run = "r08-" + Load.runId();
        String key = "lab:r08:stock:" + run;
        AtomicInteger soldOut = new AtomicInteger();
        if (m == Mode.BROKEN) jdbc.update("insert into lab_r08_stock (run_id, stock) values (?, ?)", run, STOCK);
        else redis.opsForValue().set(key, String.valueOf(STOCK), Duration.ofHours(1));

        Load.Result r = Load.run(BUYERS, 20, buyer -> {
            if (m == Mode.BROKEN) buyChecked(run, buyer, soldOut);
            else buyAtomic(run, key, buyer, soldOut);
        });

        Integer sales = jdbc.queryForObject("select count(*) from lab_r08_sale where run_id = ?", Integer.class, run);
        int sold = sales == null ? 0 : sales;
        String finalStock = m == Mode.BROKEN
                ? String.valueOf(jdbc.queryForObject("select stock from lab_r08_stock where run_id = ?", Integer.class, run))
                : redis.opsForValue().get(key);
        List<LabRun.Metric> metrics = List.of(
                metric("Stock at start", STOCK),
                metric("Buyers", BUYERS + " (20 at a time)"),
                metric("Orders created", sold),
                metric("Oversold", Math.max(0, sold - STOCK)),
                metric("Stock left (as recorded)", finalStock),
                metric("Told \"sold out\"", soldOut.get()),
                metric("p95 latency", Load.ms(r.p95())));
        String summary = sold > STOCK
                ? "Several buyers read the same stock value before anyone wrote it back: " + sold + " orders for " + STOCK
                  + " items, and the stock row still says " + finalStock + "."
                : "The check and the decrement are one atomic step in Redis: exactly " + sold + " orders, everyone else was told it's sold out.";
        return new LabRun("R08", m.id(), sold <= STOCK, summary, metrics);
    }

    private void buyChecked(String run, int buyer, AtomicInteger soldOut) {
        Integer stock = jdbc.queryForObject("select stock from lab_r08_stock where run_id = ?", Integer.class, run);
        if (stock == null || stock <= 0) {
            soldOut.incrementAndGet();
            return;
        }
        Load.sleep(PAYMENT_CHECK_MILLIS);
        jdbc.update("update lab_r08_stock set stock = ? where run_id = ?", stock - 1, run);   // lost update
        jdbc.update("insert into lab_r08_sale (run_id, buyer) values (?, ?)", run, buyer);
    }

    private void buyAtomic(String run, String key, int buyer, AtomicInteger soldOut) {
        Long left = redis.execute(TAKE_ONE, List.of(key), "1");
        if (left == null || left < 0) {
            soldOut.incrementAndGet();
            return;
        }
        Load.sleep(PAYMENT_CHECK_MILLIS);
        jdbc.update("insert into lab_r08_sale (run_id, buyer) values (?, ?)", run, buyer);
    }
}
