# Bus Monitor: every packet on this computer's RS485 bus as it goes by, whoever it is for (Baughn 2026-12-23). Show one
# address, one type, or all; Pause holds the list still to read. A filter also sorts through the last packets heard.

(def t (proc/tab))
(def KEEP 100)      # packets kept for a changed filter
(def ROWS 20)       # lines added at most each time it looks (four times a second): a full bus is faster than anyone reads
(def heard @[])     # [time packet], the oldest first
(var total 0)
(var lost 0)
(var address nil)   # the address shown (0-255, the colours are 1-16), or nil: all
(var kind nil)      # the type shown, or nil: all
(var paused false)

(def kinds (map |(get bus/types $) (sort (keys bus/types))))
(def colour-targets (tabseq [[c name] :pairs bus/colours] (string name) (+ c 1)))
(def target-colours (invert colour-targets))

(defn target-name [a] (cond (= a 0) "all" (get target-colours a (string a))))
(defn source-name [a] (if (= a 0) "-" (string a)))

(defn payload "A packet's index and value, those its type has." [p]
  (def i (string (p :index)))
  (def v (p :value))
  (case (p :type)
    :data (string/format "%-5s %d bytes %q" i (length v) (string/slice v 0 (min 24 (length v))))
    :signal (string/format "%-5s %.4g" "" v)
    :power (string/format "%-5s %.4g" "" v)
    :write (string/format "%-5s %.4g" i v)
    :reply (string/format "%-5s %.4g" i v)
    i))

(defn row [[at p]]
  (string/format "%8.1f  %-4s %-10s %-7s %s" at (source-name (p :source)) (target-name (p :target)) (string (p :type)) (payload p)))

(defn shown? [[at p]]
  (and (or (nil? kind) (= kind (p :type)))
       (or (nil? address) (= address (p :source)) (= address (p :target)))))

(defn status [&opt problem]
  (def what (cond
              problem problem
              (not ((bus/address) 1)) "This computer is not on a bus"
              paused "Paused"
              "Listening"))
  (ui/text t 4 1 -1 (cond problem :red paused :yellow :light-gray)
           (string what ".  " (if kind (string kind) "All types") ", "
                   (if address (string "address " (if (= address 0) "0 (everyone)" (target-name address))) "all addresses") ".  "
                   total " heard" (if (> lost 0) (string ", " lost " missed") ""))))

(defn relist "The list again from the packets kept." []
  (ui/remove t 3)
  (ui/log t 3 1 2 [:fill 1] [:fill 1])
  (def rows (map row (filter shown? heard)))
  (unless (empty? rows) (ui/append t 3 :white (string (string/join rows "\n") "\n"))))

(defn listen "The packets since last time, into the list." []
  (def [packets gone] (bus/tap 256))
  (def at (now))
  (def news @[])
  (each p packets
    (def e [at p])
    (array/push heard e)
    (when (shown? e) (array/push news e)))
  (+= total (length packets))
  (def before lost)
  (set lost gone)
  (when (> (length heard) KEEP) (array/remove heard 0 (- (length heard) KEEP)))
  (def skipped (- (length news) ROWS))
  (unless (empty? news)
    (def rows (map row (if (> skipped 0) (array/slice news skipped) news)))
    (when (> skipped 0) (ui/append t 3 :gray (string "          ... " skipped " more\n")))
    (ui/append t 3 :white (string (string/join rows "\n") "\n")))
  (when (or (not (empty? packets)) (not= before lost)) (status)))

(var menus nil)

(defn pause []
  (set paused (not paused))
  (ui/button t 6 46 0 8 (if paused "Resume" "Pause") pause)
  (status))

(defn clear []
  (array/clear heard)
  (set total 0)
  (relist)
  (status))

(defn show-kind [k]
  (set kind k)
  (menus)
  (relist)
  (status))

(defn show-address [text &]
  (def s (string/ascii-lower (string/trim text)))
  (def a (cond (or (empty? s) (= s "all")) nil
               (get colour-targets s (or (scan-number s) :bad))))
  (if (or (nil? a) (and (number? a) (<= 0 a 255) (= a (math/floor a))))
    (do (set address a) (relist) (status))
    (status (string "No address " s ": a number up to 255, a colour, or all"))))

(defn mark [on name] (string (if on "* " "  ") name))

(set menus
  (fn []
    (ui/menus t [["Monitor" ["Pause or resume" "p"] ["Clear" "c"] nil ["Close" "q"]]
                 ["Type" [(mark (nil? kind) "all") ""] nil ;(map |[(mark (= kind $) (string $)) ""] kinds)]]
              (fn [menu item]
                (case item
                  "Pause or resume" (pause)
                  "Clear" (clear)
                  "Close" (proc/close t)
                  (show-kind (find |(= (string $) (string/slice item 2)) kinds)))))))

(ui/place t 5 3 68 18)
(ui/clear t)
(ui/line t 5 1 0 42 "Address: " show-address)
(ui/button t 6 46 0 8 "Pause" pause)
(ui/button t 7 56 0 8 "Clear" clear)
(ui/text t 2 1 1 :gray (string/format "%8s  %-4s %-10s %-7s %-5s %s" "seconds" "from" "to" "type" "index" "value"))
(menus)
(relist)
(status)
(ui/focus t)
(var on-bus ((bus/address) 1))
(forever
  (unless paused (listen))
  (def on ((bus/address) 1))
  (unless (= on on-bus) (set on-bus on) (status))
  (sleep 0.25))
