(ns midnight-alley.engine-test
  (:require [clojure.core.async :as a]
            [clojure.test :refer [deftest is]]
            [midnight-alley.engine :as engine]
            [midnight-alley.sim :as sim]
            [midnight-alley.world :as w]))

;; These tests poll with Thread/sleep on purpose: (a/timeout) runs on the wall clock,
;; which is exactly what breaks on a stepping clock (see engine/start!).

(defn- count-snapshots
  "Tap `eng` for `ms` (monotonic time) and count the snapshots it publishes."
  [eng ms]
  (let [ch (a/chan (a/sliding-buffer 1))
        n (atom 0)
        deadline (+ (System/nanoTime) (* ms 1000000))]
    (a/tap (:snapshots eng) ch)
    (loop []
      (when (< (System/nanoTime) deadline)
        (when (a/poll! ch) (swap! n inc))
        (Thread/sleep 2)
        (recur)))
    (a/untap (:snapshots eng) ch)
    @n))

(deftest engine-ticks-steadily
  (let [world (w/new-world)
        _ (sim/spawn-rats! world 3)
        eng (engine/start! world {:tick-ms 20})
        n (count-snapshots eng 1000)]
    ((:stop! eng))
    ;; 20 ms ticks for 1 s: dozens of snapshots, not a handful
    (is (>= n 20) (str "only " n " snapshots in 1 s"))))

(deftest engine-stops
  (let [world (w/new-world)
        eng (engine/start! world {:tick-ms 20})]
    ((:stop! eng))
    (Thread/sleep 100)
    (is (zero? (count-snapshots eng 300)))))
