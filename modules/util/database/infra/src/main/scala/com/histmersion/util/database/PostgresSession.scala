package com.histmersion
package util.database

private[database] object PostgresSession:
  def initialization: String =
    """DO $$ BEGIN
      IF to_regprocedure('postgis_lib_version()') IS NOT NULL THEN
        PERFORM postgis_lib_version();
      END IF;
    END $$"""
