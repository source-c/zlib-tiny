(ns zlib-tiny.crc64-test
  (:require [clojure.test :refer :all]
            [zlib-tiny.core :refer :all])
  (:import (zlib_tiny CRC64)
           (java.util Random)
           (java.util.zip Checksum)))

(def ^:private poly (Long/parseUnsignedLong "C96C5795D7870F42" 16))

(defn- crc64-reference
  "Bit-by-bit CRC-64/XZ, independent of the table-driven implementation."
  [^bytes bs]
  (bit-not
    (reduce (fn [crc b]
              (loop [r (bit-xor crc (bit-and (long b) 0xff)) i 0]
                (if (< i 8)
                  (recur (if (odd? r)
                           (bit-xor (unsigned-bit-shift-right r 1) poly)
                           (unsigned-bit-shift-right r 1))
                         (inc i))
                  r)))
            -1
            bs)))

(defn- random-bytes ^bytes [^Random rnd n]
  (let [b (byte-array n)]
    (.nextBytes rnd b)
    b))

(deftest crc64-known-values
  (testing "CRC-64/XZ check value"
    (is (= (Long/parseUnsignedLong "995DC9BBDF1939FA" 16)
           (crc64 (.getBytes "123456789")))))
  (testing "empty input"
    (is (zero? (crc64 (byte-array 0))))))

(deftest crc64-matches-reference
  (let [rnd (Random. 64)]
    (testing "every length around the 8-byte block boundaries"
      (doseq [n (range 0 70)]
        (let [bs (random-bytes rnd n)]
          (is (= (crc64-reference bs) (crc64 bs)) (str "length " n)))))
    (testing "larger inputs"
      (doseq [n [255 256 257 4095 4096 4097 100003]]
        (let [bs (random-bytes rnd n)]
          (is (= (crc64-reference bs) (crc64 bs)) (str "length " n)))))))

(deftest crc64-incremental
  (let [rnd (Random. 7)
        bs (random-bytes rnd 1000)
        expected (crc64-reference bs)]
    (testing "offset and length are honoured"
      (let [padded (byte-array 1100)
            c (CRC64.)]
        (.nextBytes rnd padded)
        (System/arraycopy bs 0 padded 37 1000)
        (.update c padded 37 1000)
        (is (= expected (.getValue c)))))
    (testing "arbitrary chunking gives the same value"
      (doseq [chunk [1 3 7 8 9 13 64 999]]
        (let [c (CRC64.)]
          (loop [off 0]
            (when (< off 1000)
              (let [len (long (min chunk (- 1000 off)))]
                (.update c bs (int off) (int len))
                (recur (+ off len)))))
          (is (= expected (.getValue c)) (str "chunk " chunk)))))
    (testing "byte-at-a-time, through both single-byte overloads"
      (let [c1 (CRC64.)
            ^Checksum c2 (CRC64.)]
        (doseq [b bs]
          (.update c1 (byte b))
          (.update c2 (int b)))
        (is (= expected (.getValue c1)))
        (is (= expected (.getValue c2)))))
    (testing "reset starts over"
      (let [c (CRC64.)]
        (.update c (random-bytes rnd 50))
        (.reset c)
        (.update c bs)
        (is (= expected (.getValue c)))))))
