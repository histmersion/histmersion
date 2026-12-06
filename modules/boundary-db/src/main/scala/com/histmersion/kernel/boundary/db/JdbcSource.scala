package com.histmersion.kernel.boundary.db

import com.histmersion.kernel.{Newtype, Secret}
import java.sql.Connection
import java.util.Properties

object JdbcSource:
  def pool[U, L, P, N, S](url: U, login: L, password: Secret[P], application: N, size: S)(using
      urlText: Newtype.Lift[U, String, ?],
      loginText: Newtype.Lift[L, String, ?],
      passwordText: Newtype.Lift[P, String, ?],
      applicationText: Newtype.Lift[N, String, ?],
      sizeNumber: Newtype.Lift[S, Int, ?]
  ): Properties =
    val properties = Properties()
    val _ = properties.setProperty("jdbcUrl", urlText.raw(url))
    val _ = properties.setProperty("username", loginText.raw(login))
    val _ = properties.setProperty("password", passwordText.raw(password.reveal(using Secret.Use())))
    val _ = properties.setProperty("poolName", applicationText.raw(application))
    val _ = properties.setProperty("maximumPoolSize", sizeNumber.raw(size).toString)
    val _ = properties.setProperty("minimumIdle", "1")
    val _ = properties.setProperty("dataSource.ApplicationName", applicationText.raw(application))
    val _ = properties.setProperty("dataSource.tcpKeepAlive", "true")
    properties

  def loginWithPassword[L, P](connection: Connection, login: L, password: Secret[P])(using
      loginText: Newtype.Lift[L, String, ?],
      passwordText: Newtype.Lift[P, String, ?]
  ): Unit =
    val formatted = connection.prepareStatement("SELECT format('ALTER ROLE %I LOGIN PASSWORD %L', ?, ?)")
    val statement =
      try
        formatted.setString(1, loginText.raw(login))
        formatted.setString(2, passwordText.raw(password.reveal(using Secret.Use())))
        val answer = formatted.executeQuery()
        try
          val _ = answer.next()
          answer.getString(1)
        finally answer.close()
      finally formatted.close()
    val altering = connection.createStatement()
    try
      val _ = altering.execute(statement)
    finally altering.close()
