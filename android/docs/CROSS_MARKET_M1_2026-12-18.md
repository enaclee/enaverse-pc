# Cross-market M1 evidence, 2026-12-18

## Boundaries

Research only. Public closed candles from Bybit and a separate Binance control. Nothing in Android depends on this archive or on a second exchange. No order flow, account or execution data. The forward checks below are three deliberately simple controls, not scores for ENACORE.

## Frozen descriptive panel

Freeze at 15:30 UTC on 18 December. Use the first 2,060 consecutive minutes starting 2026-12-17 05:09 UTC. Each minute must have the six active symbols on both spot and linear markets on both venues. For this panel the first 1,236 minutes are development data. Omit five minutes at the boundary. The next 407 minutes form a second descriptive block. Keep the last 412 minutes outside all correlation calculations. This is a local split for this check only, without any claim of an independently sealed test set.

Within each venue evaluate all 12 × 11 ordered pairs, with no ranking or best-lag choice. Match both correlations on exactly the same minute origins within each block. Use one-minute log returns and require the next return too. This yields 1,234 and 405 rows per directed pair. Report the full 528 rows, including missing estimates if variance is zero. No causality or predictive accuracy follows. Bybit has **zero** paired inputs available by the original decision deadline in these blocks. The data came from a later backfill. Do not replay them as live observations.

| Venue, second block | Median signed same-minute correlation | Largest absolute next-minute correlation |
|---|---:|---:|
| Bybit | 0.75963 | 0.15875 |
| Binance | 0.78585 | 0.07870 |

The linear BTC to linear ETH pair on Bybit gave 0.8812 within the same minute and 0.0305 one minute ahead. The independent computation on the archived Bybit strings agreed with both SQL estimates on all 264 Bybit rows to within 3e-15. The two venues must never be treated as independent samples of a trading strategy.

Use the following read-only query in the research schema. Check the dataset digest by replacing the final SELECT with the second block. Expected SHA-256 is `bfc834f2118acf64723d6edd7b2e8ffbfadc31b2d785666570de7001ca0dbabb`.

```sql
WITH px AS (
 SELECT source, market_type || ':' || symbol AS id, open_time, close, observed_at,
        (epoch_ms(open_time)-1797484140000)//60000 AS i
 FROM enacore_research.m1_complete24_v1(TIMESTAMPTZ '2026-12-18T15:30:00Z')
 WHERE open_time >= to_timestamp(1797484140) AND open_time < to_timestamp(1797583020)
), split AS (
 SELECT *, CASE WHEN i < 1236 THEN 'train' ELSE 'validation' END AS part
 FROM px WHERE i<1236 OR i>=1241
), returns AS (
 SELECT a.source, a.id, a.part, a.i, 10000*ln(a.close/b.close) AS ret,
        greatest(a.observed_at,b.observed_at) <= a.open_time + INTERVAL '90 seconds' AS ontime
 FROM split a JOIN split b ON a.source=b.source AND a.id=b.id
     AND a.part=b.part AND a.i=b.i+1
), paired AS (
 SELECT a.source,a.part,a.i,a.id AS driver,b.id AS response,a.ret AS x,
        b.ret AS y,c.ret AS y_next,a.ontime AND b.ontime AS both_on_time
 FROM returns a JOIN returns b ON a.source=b.source AND a.part=b.part
     AND a.i=b.i AND a.id<>b.id
 JOIN returns c ON b.source=c.source AND b.id=c.id AND b.part=c.part AND b.i+1=c.i
)
SELECT source, part, driver, response, count(*) AS n, sum(both_on_time::INT) AS timely_n,
       corr(x,y) AS r_same, corr(x,y_next) AS r_next
FROM paired GROUP BY ALL ORDER BY 1,2,3,4;
```

```sql
SELECT sha256(string_agg(concat_ws('|',source,id,epoch_ms(open_time),printf('%.17g',close),epoch_us(observed_at)),chr(10) ORDER BY source,id,open_time)) AS digest FROM split;
```

## Prospective spot comparison

One origin is the UTC minute boundary. Allow up to 30 seconds for receipt and ledger entry. Use only the previous two complete Bybit WebSocket minutes for all six spot and linear pairs. Each close must match the canonical research store. A partial batch issues nothing. Log the actual issue time. Target the linear close at the end of the origin minute. A late run cannot reconstruct an earlier issue. Controls predict unchanged price, repetition of the linear return, and repetition of the same symbol's spot return. No fitting, adaptive choice, trading or application integration. Each occasion provides one time cluster across the six correlated symbols.

For both queries start with the following common CTE. Append one suffix without a semicolon between them. The forecast suffix starts with a comma. Bind COMMIT_SHA to the exact Git revision containing this protocol. A single research writer inserts the results by name into forecast_observations or forecast_outcomes with ON CONFLICT DO NOTHING. Never update old records. Check the inserted IDs and timestamps before the target closes. Sampled origins are opportunistic. A skipped minute says nothing about forecast quality.

```sql
WITH raw AS (
 SELECT c.symbol,c.market_type,c.open_time,c.observed_at,c.published_at,c.object_key,c.ohlcv,
        (c.ohlcv::JSON->>3)::DOUBLE AS px, m.observed_at AS recorded
 FROM enacore_research.m1_capture_v1 c
 JOIN enacore_research.m1_asof_v1(now()) m
   USING(source,market_type,symbol,open_time)
 WHERE c.source='bybit' AND c.protocol='enaverse-ws-m1-v2'
   AND c.market_type IN ('spot','linear')
   AND c.symbol IN ('BTCUSDT','ETHUSDT','SOLUSDT','XRPUSDT','DOGEUSDT','HYPEUSDT')
   AND starts_with(c.object_key,'m1/')
   AND c.published_at>=c.open_time+INTERVAL '59999 milliseconds'
   AND c.published_at<=c.observed_at+INTERVAL '2 seconds'
   AND c.observed_at BETWEEN c.open_time+INTERVAL '60 seconds' AND c.open_time+INTERVAL '90 seconds'
   AND c.imported_at<=now() AND c.imported_at>=c.observed_at AND c.observed_at<=now()
   AND (m.open,m.high,m.low,m.close,m.volume) =
       ((c.ohlcv::JSON->>0)::DOUBLE,(c.ohlcv::JSON->>1)::DOUBLE,(c.ohlcv::JSON->>2)::DOUBLE,(c.ohlcv::JSON->>3)::DOUBLE,(c.ohlcv::JSON->>4)::DOUBLE)
   AND NOT EXISTS (SELECT 1 FROM enacore_research.m1_capture_v1 v
    WHERE v.source=c.source AND v.symbol=c.symbol AND v.market_type=c.market_type
      AND v.open_time=c.open_time AND v.observed_at<=now()
      AND v.ohlcv::DOUBLE[] IS DISTINCT FROM c.ohlcv::DOUBLE[])
   AND NOT EXISTS (SELECT 1 FROM enacore_research.market_candles z
    WHERE z.source=c.source AND z.symbol=c.symbol AND z.market_type=c.market_type
      AND z.open_time=c.open_time AND z.interval_seconds=60 AND z.observed_at<=now()
      AND (z.open,z.high,z.low,z.close,z.volume,z.is_closed)
       IS DISTINCT FROM (m.open,m.high,m.low,m.close,m.volume,true))
 QUALIFY row_number() OVER (PARTITION BY c.market_type,c.symbol,c.open_time
            ORDER BY c.observed_at,c.object_key)=1
)
```

### Forecast suffix

```sql
, clock AS (
 SELECT date_trunc('minute',now()) AS origin
), inputs AS (
 SELECT raw.*,origin FROM raw CROSS JOIN clock
 WHERE open_time IN (origin-INTERVAL '1 minute',origin-INTERVAL '2 minutes')
   AND now()<=origin+INTERVAL '30 seconds'
), proof AS (
 SELECT sha256(string_agg(concat_ws('|',market_type,symbol,epoch_ms(open_time),ohlcv,
        epoch_us(observed_at),epoch_us(published_at),object_key),chr(10)
        ORDER BY market_type,symbol,open_time)) AS digest
 FROM inputs HAVING count(*)=24
), legs AS (
 SELECT symbol,origin,
   max(px) FILTER (WHERE market_type='linear' AND open_time=origin-INTERVAL '1 minute') AS p1,
   max(px) FILTER (WHERE market_type='linear' AND open_time=origin-INTERVAL '2 minutes') AS p0,
   max(px) FILTER (WHERE market_type='spot' AND open_time=origin-INTERVAL '1 minute') AS s1,
   max(px) FILTER (WHERE market_type='spot' AND open_time=origin-INTERVAL '2 minutes') AS s0
 FROM inputs GROUP BY symbol,origin
), candidates AS (
 SELECT symbol,origin,p1,digest,model,estimate
 FROM legs CROSS JOIN proof CROSS JOIN LATERAL (VALUES
    ('flat',p1),('own',p1*(p1/p0)),('spot',p1*(s1/s0))) AS hypotheses(model,estimate)
)
SELECT sha256(concat_ws('|','bybit-peer-1m-v1',epoch_ms(origin),symbol,model)) AS forecast_id,
 'bybit' AS source,'linear' AS market_type,symbol,'bybit-peer-1m-v1/'||model AS model_version,
 'COMMIT_SHA' AS code_commit,origin AS origin_time,now() AS issued_at,
 origin+INTERVAL '1 minute' AS target_time,p1 AS anchor_price,estimate AS predicted_price,digest AS input_digest
FROM candidates WHERE isfinite(estimate) AND estimate>0
QUALIFY count(*) OVER ()=18
```

### Outcome suffix

```sql
SELECT f.forecast_id,r.observed_at,r.px AS actual_price,f.source,
       sha256(concat_ws('|',r.object_key,r.market_type,r.symbol,epoch_ms(r.open_time),
              r.ohlcv,epoch_us(r.observed_at),epoch_us(r.published_at))) AS evidence_digest
FROM enacore_research.forecast_observations f
JOIN raw r ON r.market_type=f.market_type AND r.symbol=f.symbol AND r.open_time=f.origin_time
WHERE f.source='bybit' AND f.market_type='linear'
 AND f.model_version IN ('bybit-peer-1m-v1/flat','bybit-peer-1m-v1/own','bybit-peer-1m-v1/spot')
 AND f.target_time=f.origin_time+INTERVAL '1 minute'
 AND f.issued_at BETWEEN f.origin_time AND f.origin_time+INTERVAL '30 seconds'
 AND r.observed_at>=f.target_time AND f.target_time<=now()
 AND NOT EXISTS (SELECT 1 FROM enacore_research.forecast_outcomes o WHERE o.forecast_id=f.forecast_id)
```

Keep missing outcomes unscored and preserve issued rows. Check later disputes before scoring. Compare absolute log errors in basis points only on identical targets and complete triples. One or a few origins are a check of the pipeline only. No promotion or model calibration from this check.
