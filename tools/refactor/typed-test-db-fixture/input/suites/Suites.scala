package fixture.suites

import fixture.db.TestDb
import fixture.config.DbConfig

class AliasedSuite:
  private val testDb = TestDb.url
  private val base = DbConfig(TestDb.dbUrl.getOrElse(DbConfig.Url("jdbc:none")), "u")
  def ignored: Boolean = testDb.isEmpty
  def config: DbConfig = base.copy(url = DbConfig.Url(testDb.get))
  def direct: DbConfig = base.copy(url = DbConfig.Url(TestDb.url.get))
  def renamed: DbConfig = base.copy(url = DbConfig.Url(testDb.get.replace("a", "b")))
