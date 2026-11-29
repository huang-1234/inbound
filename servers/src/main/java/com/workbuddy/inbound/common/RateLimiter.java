package com.workbuddy.inbound.common;

public interface RateLimiter {
    boolean allow(String key, int max, long windowMillis);

    class InMemory implements RateLimiter {
        private final java.util.Map<String, java.util.Deque<Long>> windows = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public boolean allow(String key, int max, long windowMillis) {
            long now = System.currentTimeMillis();
            java.util.Deque<Long> dq = windows.computeIfAbsent(key, k -> new java.util.concurrent.ConcurrentLinkedDeque<>());
            synchronized (dq) {
                while (!dq.isEmpty() && now - dq.peekFirst() >= windowMillis) dq.pollFirst();
                if (dq.size() >= max) return false;
                dq.addLast(now);
                return true;
            }
        }
    }
}
