package com.histmersion
package server

import domain.automation.subjects.{OpenWork, OpenWorkService}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryOpenWorkServiceSuite extends OpenWorkServiceContract:
  protected def withService[A](snapshot: OpenWork.Snapshot)(use: OpenWorkService => A): A =
    use(OpenWorkService.InMemory(AtomicReference(snapshot)))
