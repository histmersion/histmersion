package com.histmersion.canary.capability

import scala.caps.SharedCapability

trait Tx extends SharedCapability

final class ReadTx extends Tx:
  def query(): String = "row"
  def cursor(): Iterator[String]^{this} = Iterator("row")

final class Transactor:
  def read[A](work: ReadTx ?=> A): A = work(using ReadTx())

final class Granted extends SharedCapability:
  def check(): Boolean = true

object Grants:
  def withGrant[A](work: Granted ?=> A): A = work(using Granted())

final class Http extends SharedCapability:
  def get(url: String): String = url
