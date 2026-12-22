package com.histmersion.util.runtime.canary

final class Inherited:
  def slot(): InheritableThreadLocal[String] = new InheritableThreadLocal[String]()
