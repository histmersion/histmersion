package com.histmersion
package util.identity

import util.database.{SharedMemory, SharedTransactor}

final class InMemoryOriginServiceSuite extends OriginServiceContract:
  protected def withScope[A](origin: Option[Origin])(use: (OriginService, SharedTransactor) => A): A =
    val memory = SharedMemory()
    use(OriginService.InMemory(memory.cell(origin)), memory)
