package com.histmersion
package db
import com.histmersion.util.database.given

class LoggingSuite extends munit.FunSuite:
  test("SLF4J is bound to scribe, not to the no-op fallback"):
    val factory = org.slf4j.LoggerFactory.getILoggerFactory
    assert(!factory.isInstanceOf[org.slf4j.helpers.NOPLoggerFactory], factory.getClass.getName)
    assert(factory.getClass.getName.startsWith("scribe."), factory.getClass.getName)
