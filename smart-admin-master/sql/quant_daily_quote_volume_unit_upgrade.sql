-- Historical daily-volume unit repair (MySQL 5.7 compatible).
-- Canonical unit: shares. Legacy rows stored lots, making
-- amount / volume / close_price close to 100 instead of 1.
-- Back up the database and run this during a maintenance window.
-- The predicate becomes false after repair, so this script is idempotent.

SELECT COUNT(*) AS rows_to_repair,
       MIN(trade_date) AS earliest_date,
       MAX(trade_date) AS latest_date
FROM t_quant_daily_quote
WHERE volume > 0
  AND amount > 0
  AND close_price > 0
  AND amount / volume / close_price BETWEEN 50 AND 150
  AND volume <= 92233720368547758;

DROP PROCEDURE IF EXISTS repair_quant_daily_volume_unit;

DELIMITER $$

CREATE PROCEDURE repair_quant_daily_volume_unit()
BEGIN
    DECLARE v_cursor BIGINT DEFAULT 0;
    DECLARE v_batch_end BIGINT DEFAULT 0;
    DECLARE v_max_id BIGINT DEFAULT 0;
    DECLARE v_repaired BIGINT DEFAULT 0;
    DECLARE v_batch_size BIGINT DEFAULT 50000;

    SELECT COALESCE(MAX(daily_quote_id), 0)
      INTO v_max_id
      FROM t_quant_daily_quote;

    WHILE v_cursor < v_max_id DO
        SET v_batch_end = LEAST(v_cursor + v_batch_size, v_max_id);

        START TRANSACTION;
        UPDATE t_quant_daily_quote
           SET volume = volume * 100,
               update_time = NOW()
         WHERE daily_quote_id > v_cursor
           AND daily_quote_id <= v_batch_end
           AND volume > 0
           AND amount > 0
           AND close_price > 0
           AND amount / volume / close_price BETWEEN 50 AND 150
           AND volume <= 92233720368547758;
        SET v_repaired = v_repaired + ROW_COUNT();
        COMMIT;

        SET v_cursor = v_batch_end;
    END WHILE;

    SELECT v_repaired AS repaired_rows;
END$$

DELIMITER ;

CALL repair_quant_daily_volume_unit();
DROP PROCEDURE IF EXISTS repair_quant_daily_volume_unit;

SELECT COUNT(*) AS remaining_rows
FROM t_quant_daily_quote
WHERE volume > 0
  AND amount > 0
  AND close_price > 0
  AND amount / volume / close_price BETWEEN 50 AND 150
  AND volume <= 92233720368547758;
