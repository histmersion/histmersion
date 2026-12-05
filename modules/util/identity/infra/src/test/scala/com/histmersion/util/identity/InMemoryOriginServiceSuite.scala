package com.histmersion.util.identity

final class InMemoryOriginServiceSuite extends OriginServiceContract:
  protected def withService[A](origin: Option[Origin])(use: OriginService => A): A =
    use(OriginService.InMemory(origin))
