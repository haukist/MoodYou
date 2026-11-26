package io.github.haukist.moodyou.domain

import java.util.concurrent.atomic.AtomicLong

/** Lets an action through once per epoch value (e.g. once per app lock). Thread-safe. */
internal class OncePerEpochGate {
  private val lastEpoch = AtomicLong(Long.MIN_VALUE)

  /** True the first time it is called with [epoch]; false for repeated calls with the same value. */
  fun tryEnter(epoch: Long): Boolean = lastEpoch.getAndSet(epoch) != epoch
}
