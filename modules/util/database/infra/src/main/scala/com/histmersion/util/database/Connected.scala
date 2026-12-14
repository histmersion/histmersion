package com.histmersion
package util.database

import domain.kernel.database.{ReadTx, WriteTx}

import com.augustnagro.magnum.DbCon

sealed trait Connected:
  private[database] def connection: DbCon
  private[database] def observer: Sql.Observer

object Connected:
  final class Read private[database] (
      private[database] val connection: DbCon,
      private[database] val observer: Sql.Observer = Sql.Observer.none
  ) extends Connected,
        ReadTx

  final class Write private[database] (
      private[database] val connection: DbCon,
      private[database] val observer: Sql.Observer = Sql.Observer.none
  ) extends Connected,
        WriteTx

  private[database] def observed(transaction: ReadTx): Sql.Observer = transaction match
    case connected: Connected => connected.observer
    case foreign              =>
      throw IllegalStateException(s"${foreign.getClass.getName} is a transaction util.database did not open")

  private[database] def of(transaction: ReadTx): DbCon = transaction match
    case connected: Connected => connected.connection
    case foreign              =>
      throw IllegalStateException(s"${foreign.getClass.getName} is a transaction util.database did not open")
