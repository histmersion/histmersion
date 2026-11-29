package fixture.suites

import fixture.db.TestDb

class RemovedSuite:
  private val testDb = TestDb.url
  def ignored: Boolean = testDb.isEmpty
  def url = TestDb.dbUrl.get
