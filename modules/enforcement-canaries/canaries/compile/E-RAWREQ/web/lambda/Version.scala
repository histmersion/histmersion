package com.histmersion.web.canary

import org.scalajs.dom.*

final class Version:
  def ask(addresses: List[String]): Unit = addresses.foreach(address => fetch(Address(address)))
