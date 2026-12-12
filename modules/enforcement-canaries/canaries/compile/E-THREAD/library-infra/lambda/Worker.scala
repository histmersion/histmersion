package com.histmersion.domain.library.canary

final class Worker:
  def start(works: List[Runnable]): Unit = works.foreach(work => new Thread(work).start())
