package com.histmersion.domain.library.canary

final class Renamer:
  def renamed(rename: Title => Title, title: Title): Title = rename(title)
