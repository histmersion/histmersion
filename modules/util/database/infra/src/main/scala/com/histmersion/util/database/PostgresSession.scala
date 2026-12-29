package com.histmersion
package util.database

private[database] object PostgresSession:
  def initialization: String =
    """DO $$ BEGIN
      PERFORM set_config('plan_cache_mode', 'force_custom_plan', false);
      PERFORM set_config('random_page_cost', '1.1', false);
      IF to_regprocedure('postgis_lib_version()') IS NOT NULL THEN
        PERFORM postgis_lib_version();
      END IF;
    END $$"""
