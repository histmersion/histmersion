package com.histmersion.web.canary

import org.scalajs.dom.{fetch, Address}

final class Version:
  def ask(): Unit = fetch(Address("/api/version"))
