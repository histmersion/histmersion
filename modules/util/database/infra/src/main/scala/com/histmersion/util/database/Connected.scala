package com.histmersion.util.database

import com.augustnagro.magnum.DbCon
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}

sealed trait Connected:
  private[database] def connection: DbCon

final class ReadConnected private[database] (private[database] val connection: DbCon) extends Connected, ReadTx

final class WriteConnected private[database] (private[database] val connection: DbCon) extends Connected, WriteTx

object Connected:
  private[database] def of(transaction: ReadTx): DbCon = transaction match
    case connected: Connected => connected.connection
    case foreign              =>
      throw IllegalStateException(s"${foreign.getClass.getName} is a transaction util.database did not open")
