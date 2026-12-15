package com.histmersion
package server

import org.ekrich.config.ConfigFactory

object PostgresFixture:
  def searchPath: Option[String] =
    Some(ConfigFactory.parseResources("postgres-fixture.conf").resolve().getString("search-path"))
