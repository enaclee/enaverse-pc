-- Read-only preflight for the bounded 2026-12-19 first recovery batch.
-- Connect to the intended research database before running; this query does not write.
WITH limits AS (
    SELECT TIMESTAMPTZ '2026-12-19 00:22:00+00' AS lo,
           TIMESTAMPTZ '2026-12-19 01:51:00+00' AS hi
),
streams AS (
    SELECT source, market_type, symbol
    FROM (VALUES ('binance'), ('bybit')) s(source)
    CROSS JOIN (VALUES ('spot'), ('linear')) m(market_type)
    CROSS JOIN (VALUES ('BTCUSDT'), ('ETHUSDT'), ('SOLUSDT'), ('XRPUSDT'),
                       ('DOGEUSDT'), ('HYPEUSDT')) p(symbol)
),
expected AS (
    SELECT streams.*, t.open_time
    FROM streams CROSS JOIN limits
    CROSS JOIN LATERAL generate_series(lo, hi, INTERVAL '1 minute') t(open_time)
),
evidence AS (
    SELECT c.*, try_cast(ohlcv AS DOUBLE[]) AS a
    FROM enacore_research.m1_capture_v1 c CROSS JOIN limits
    WHERE c.protocol='enaverse-ws-m1-v2' AND c.open_time BETWEEN lo AND hi
),
inspected AS (
    SELECT *, coalesce(
        length(a)=5 AND list_count(a)=5 AND list_bool_and(list_transform(a,lambda v: isfinite(v)))
        AND a[3]>0 AND a[3]<=least(a[1],a[4]) AND a[2]>=greatest(a[1],a[4]) AND a[5]>=0
        AND open_time+INTERVAL '1 minute'<=published_at AND published_at<=observed_at
        AND observed_at<=imported_at AND imported_at<=now()
        AND split_part(object_key,'/',1)='m1'
        AND split_part(object_key,'/',2)=strftime(open_time AT TIME ZONE 'UTC','%Y-%m-%d')
        AND try_cast(split_part(split_part(object_key,'/',3),'-',1) AS BIGINT)=epoch_ms(open_time),
        false
    ) AS eligible FROM evidence
),
evidence_keys AS (
    SELECT source,market_type,symbol,open_time,count(*) AS evidence_rows FROM inspected GROUP BY ALL
),
baseline AS (
    SELECT source,market_type,symbol,count(*) AS base_rows,
           count(*) FILTER (WHERE is_closed AND observed_at>=open_time+INTERVAL '1 minute'
               AND observed_at<=now() AND isfinite(open) AND isfinite(high) AND isfinite(low)
               AND isfinite(close) AND isfinite(volume) AND low>0 AND low<=least(open,close)
               AND high>=greatest(open,close) AND volume>=0) AS valid_base_rows
    FROM enacore_research.market_candles c CROSS JOIN limits
    WHERE c.interval_seconds=60 AND c.open_time=lo-INTERVAL '1 minute' GROUP BY ALL
),
canonical AS (
    SELECT c.* FROM enacore_research.market_candles c
    SEMI JOIN expected USING(source,market_type,symbol,open_time) WHERE c.interval_seconds=60
),
canonical_keys AS (
    SELECT source,market_type,symbol,open_time,count(*) AS canonical_rows FROM canonical GROUP BY ALL
),
unexpected AS (
    SELECT count(*) AS unexpected_evidence_rows
    FROM evidence ANTI JOIN expected USING(source,market_type,symbol,open_time)
)
SELECT k.source,k.market_type,k.symbol,k.open_time,60 AS interval_seconds,
       i.observed_at,i.published_at,i.imported_at,i.protocol,i.object_key,
       i.a[1] AS open,i.a[2] AS high,i.a[3] AS low,i.a[4] AS close,i.a[5] AS volume,
       true AS is_closed,u.unexpected_evidence_rows,
       CASE
         WHEN coalesce(x.evidence_rows,0)=0 THEN 'MISSING_EVIDENCE'
         WHEN x.evidence_rows<>1 THEN 'DUPLICATE_EVIDENCE'
         WHEN NOT i.eligible THEN 'INVALID_EVIDENCE'
         WHEN coalesce(b.base_rows,0)<>1 OR coalesce(b.valid_base_rows,0)<>1 THEN 'BAD_PREDECESSOR'
         WHEN coalesce(y.canonical_rows,0)=0 THEN 'READY'
         WHEN y.canonical_rows<>1 THEN 'CANONICAL_DUPLICATE'
         WHEN (c.observed_at,c.open,c.high,c.low,c.close,c.volume,c.is_closed) IS DISTINCT FROM
              (i.observed_at,i.a[1],i.a[2],i.a[3],i.a[4],i.a[5],true) THEN 'CANONICAL_CONFLICT'
         ELSE 'ALREADY_IDENTICAL'
       END AS status
FROM expected k CROSS JOIN unexpected u LEFT JOIN evidence_keys x USING(source,market_type,symbol,open_time)
LEFT JOIN inspected i ON x.evidence_rows=1 AND (i.source,i.market_type,i.symbol,i.open_time)=(k.source,k.market_type,k.symbol,k.open_time)
LEFT JOIN baseline b ON (b.source,b.market_type,b.symbol)=(k.source,k.market_type,k.symbol)
LEFT JOIN canonical_keys y ON (y.source,y.market_type,y.symbol,y.open_time)=(k.source,k.market_type,k.symbol,k.open_time)
LEFT JOIN canonical c ON y.canonical_rows=1 AND (c.source,c.market_type,c.symbol,c.open_time)=(k.source,k.market_type,k.symbol,k.open_time);
