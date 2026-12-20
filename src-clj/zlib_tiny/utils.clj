(ns zlib-tiny.utils)

(def ^:private hex-chars (.toCharArray "0123456789abcdef"))

(def ^:private byte-array-class (Class/forName "[B"))

(defn hexlify
  "Returns the lowercase hex representation of the given bytes.
  Anything that is not a byte array (nil, a sequence of numbers ...) is
  formatted element by element, exactly as versions before 0.7.0 did."
  ^String [b]
  (if (instance? byte-array-class b)
    (let [^bytes b b
          n (alength b)
          ^chars digits hex-chars
          ^chars out (char-array (* 2 n))]
      (loop [i 0]
        (when (< i n)
          (let [v (bit-and (aget b i) 0xff)
                j (* 2 i)]
            (aset out j (aget digits (bit-shift-right v 4)))
            (aset out (inc j) (aget digits (bit-and v 0x0f)))
            (recur (inc i)))))
      (String. out))
    ;; legacy form: a number wider than a byte keeps all of its digits
    (->> (map #(format "%02x" %) b)
         (apply str))))

(defn- hex-digit
  "Value of the hex digit at index i of s, or throws NumberFormatException."
  ^long [^String s ^long i]
  (let [d (Character/digit (.charAt s i) 16)]
    (when (neg? d)
      (throw (NumberFormatException. (str "Invalid hex digit at index " i))))
    d))

(defn unhexlify
  "Returns the bytes for the given hex string (or sequence of characters).
  Leading and trailing whitespace is ignored. A pair may be a sign followed by
  one digit (\"+f\" is 0x0f, \"-f\" is 0xf1), as versions before 0.7.0 allowed.
  Throws NumberFormatException (an IllegalArgumentException) if it has an odd
  number of characters or a non-hex character."
  ^bytes [s]
  (let [^String s (cond
                    (nil? s) ""
                    (instance? CharSequence s) (str s)
                    ;; anything seqable: a seq or vector of characters, a
                    ;; char[], a java.util.List ...
                    :else (apply str (seq s)))
        s (.trim s)
        n (.length s)]
    (when (odd? n)
      (throw (NumberFormatException.
               (str "Hex string must have an even number of characters, got " n))))
    (let [^bytes out (byte-array (quot n 2))]
      (loop [i 0]
        (when (< i n)
          (let [c (.charAt s i)
                v (case c
                    ;; legacy signed form
                    \+ (hex-digit s (inc i))
                    \- (- (hex-digit s (inc i)))
                    (bit-or (bit-shift-left (hex-digit s i) 4)
                            (hex-digit s (inc i))))]
            (aset out (quot i 2) (unchecked-byte v))
            (recur (+ i 2)))))
      out)))
