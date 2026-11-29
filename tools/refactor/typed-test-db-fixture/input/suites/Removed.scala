package fixture.suites

import fixture.db.TestDb
import fixture.config.DbConfig

class RemovedSuite:
  private val testDb = TestDb.url
  def ignored: Boolean = testDb.isEmpty
  def url = DbConfig.Url(testDb.get)
