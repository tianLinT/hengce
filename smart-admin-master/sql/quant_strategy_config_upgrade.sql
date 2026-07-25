-- Existing installations: run once on MySQL 5.7 or 8.0.
ALTER TABLE `t_quant_factor_config`
  ADD COLUMN `buy_score` int NOT NULL DEFAULT 75,
  ADD COLUMN `hold_score` int NOT NULL DEFAULT 60,
  ADD COLUMN `sell_score` int NOT NULL DEFAULT 45,
  ADD COLUMN `reduce_position_pct` int NOT NULL DEFAULT 50,
  ADD COLUMN `atr_stop_multiplier` decimal(6,2) NOT NULL DEFAULT 2.00,
  ADD COLUMN `atr_take_profit_multiplier` decimal(6,2) NOT NULL DEFAULT 4.00,
  ADD COLUMN `max_holding_days` int NOT NULL DEFAULT 20,
  ADD COLUMN `cooldown_days` int NOT NULL DEFAULT 3;
