package com.histmersion.canary.capability

import scala.caps.SharedCapability

final class Granted extends SharedCapability:
  def check(): Boolean = true

object Grants:
  def withGrant[A](work: Granted ?=> A): A = work(using Granted())

final class Http extends SharedCapability:
  def get(url: String): String = url
