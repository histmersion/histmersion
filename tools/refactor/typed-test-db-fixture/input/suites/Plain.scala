package fixture.suites

import fixture.db.TestDb
import fixture.config.DbConfig

class PlainSuite:
  private val testDb = TestDb.url
  def ignored: Boolean = testDb.isEmpty
  def url = DbConfig.Url(testDb.get)

class OtherSuite:
  private val testDb = Option("jdbc:postgresql://elsewhere/x_test")
  def url = DbConfig.Url(testDb.get)
