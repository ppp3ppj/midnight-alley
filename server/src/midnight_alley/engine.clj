(ns midnight-alley.engine
  "The night cycle: a loop that ticks the world forward, applies commands from the
  player, and publishes a snapshot (on a core.async channel) after every tick."
  (:require [clojure.core.async :as a]
            [midnight-alley.sim :as sim]
            [midnight-alley.world :as w])
  (:import (java.util.concurrent Executors ThreadFactory TimeUnit)))

(defn- handle-command! [world {:keys [type x safe?]}]
  (case type
    :drop-food (dotimes [_ 5]
                 (w/drop-food! world (mod (+ x (- (rand 80.0) 40.0)) w/world-width)))
    :set-mode (sim/set-mode! world safe?)
    :reset (sim/restart! world)
    nil))

(defn- drain-commands! [world cmd-ch]
  (loop []
    (when-let [cmd (a/poll! cmd-ch)]
      (handle-command! world cmd)
      (recur))))

(defn- log-error
  "A loop that throws dies silently while the HTTP server keeps answering, so
  report the error and let the caller keep looping."
  [msg ^Throwable t]
  (binding [*out* *err*] (println msg (.getMessage t)))
  (.printStackTrace t))

(defn start!
  "Start the loop. Returns {:cmd-ch :snapshots :stop!}.
  Put {:type :drop-food :x 500.0} or {:type :set-mode :safe? false} on :cmd-ch.
  Tap :snapshots (a mult) to receive one snapshot per tick."
  ([world] (start! world {}))
  ([world {:keys [tick-ms] :or {tick-ms 100}}]
   (let [cmd-ch (a/chan 64)
         out-ch (a/chan (a/sliding-buffer 1))
         last-ns (volatile! (System/nanoTime))
         ;; Not (a/timeout ...): core.async builds its expiry from the wall clock
         ;; (System/currentTimeMillis), so a clock that steps (WSL2 does) can park the loop
         ;; for minutes. A ScheduledExecutor waits on System/nanoTime, which is monotonic.
         exec (Executors/newSingleThreadScheduledExecutor
                (reify ThreadFactory
                  (newThread [_ r] (doto (Thread. ^Runnable r "midnight-alley-engine")
                                     (.setDaemon true)))))
         tick! (fn []
                 ;; a scheduled task that throws is cancelled for good, so never let one escape
                 (try
                   (let [now (System/nanoTime)
                         dt (min 0.25 (/ (- now @last-ns) 1e9))]
                     (vreset! last-ns now)
                     (drain-commands! world cmd-ch)
                     (let [events (sim/step! world dt)]
                       (a/put! out-ch (sim/snapshot world events))))
                   (catch Throwable t (log-error "engine tick failed:" t))))]
     (.scheduleWithFixedDelay exec ^Runnable tick! tick-ms tick-ms TimeUnit/MILLISECONDS)
     {:cmd-ch    cmd-ch
      :snapshots (a/mult out-ch)
      :stop!     #(.shutdownNow exec)})))
