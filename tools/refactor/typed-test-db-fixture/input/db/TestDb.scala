package fixture.db

import fixture.config.DbConfig

object TestDb:
  lazy val url: Option[String] = sys.env.get("FIXTURE_TEST_DB_URL")
  lazy val dbUrl: Option[DbConfig.Url] = url.map(DbConfig.Url(_))
