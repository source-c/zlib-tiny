(ns zlib-tiny.resources-test
  "Native Inflater/Deflater handles must be released when a stream is closed."
  (:require [clojure.test :refer :all]
            [zlib-tiny.core :refer :all])
  (:import (java.util.zip Deflater Inflater InflaterInputStream DeflaterInputStream)
           (java.io ByteArrayInputStream InputStream IOException)
           (zlib_tiny OwnedInflaterInputStream OwnedDeflaterInputStream)))

(def test-string "The quick brown fox jumps over the lazy dog")

(defn- raw-deflate ^bytes [^bytes b]
  (let [deflater (Deflater. Deflater/DEFAULT_COMPRESSION true)]
    (try
      (force-byte-array (DeflaterInputStream. (ByteArrayInputStream. b) deflater))
      (finally (.end deflater)))))

(defn- ended?
  "An ended Inflater/Deflater refuses every further call."
  [x]
  (try
    (if (instance? Inflater x)
      (.reset ^Inflater x)
      (.reset ^Deflater x))
    false
    (catch RuntimeException _ true)))

(defn- failing-close-stream ^InputStream [^bytes b]
  (proxy [ByteArrayInputStream] [b]
    (close [] (throw (IOException. "close failed")))))

(deftest jdk-streams-do-not-end-supplied-codecs
  ;; Documents the JDK behaviour the Owned* streams exist to correct.
  (testing "InflaterInputStream leaves a supplied Inflater open"
    (let [inflater (Inflater. true)
          stream (InflaterInputStream. (ByteArrayInputStream. (raw-deflate (str->bytes test-string)))
                                       inflater)]
      (.close stream)
      (is (not (ended? inflater)))
      (.end inflater)))
  (testing "DeflaterInputStream leaves a supplied Deflater open"
    (let [deflater (Deflater. 9)
          stream (DeflaterInputStream. (ByteArrayInputStream. (str->bytes test-string)) deflater)]
      (.close stream)
      (is (not (ended? deflater)))
      (.end deflater))))

(deftest owned-inflater-stream
  (testing "close ends the Inflater"
    (let [inflater (Inflater. true)
          stream (OwnedInflaterInputStream.
                   (ByteArrayInputStream. (raw-deflate (str->bytes test-string)))
                   inflater)]
      (is (not (ended? inflater)))
      (is (= test-string (bytes->str (force-byte-array stream))))
      (is (ended? inflater))))
  (testing "close without reading ends the Inflater, and closing twice is safe"
    (let [inflater (Inflater. true)
          stream (OwnedInflaterInputStream. (ByteArrayInputStream. (byte-array 0)) inflater)]
      (.close stream)
      (.close stream)
      (is (ended? inflater))))
  (testing "the Inflater is ended even when the underlying close fails"
    (let [inflater (Inflater. true)
          stream (OwnedInflaterInputStream. (failing-close-stream (byte-array 0)) inflater)]
      (is (thrown? IOException (.close stream)))
      (is (ended? inflater)))))

(deftest owned-deflater-stream
  (testing "close ends the Deflater"
    (let [deflater (Deflater. 9)
          stream (OwnedDeflaterInputStream. (ByteArrayInputStream. (str->bytes test-string))
                                            deflater)
          compressed (force-byte-array stream)]
      (is (ended? deflater))
      (is (= test-string (bytes->str (force-byte-array (inflate compressed)))))))
  (testing "close without reading ends the Deflater, and closing twice is safe"
    (let [deflater (Deflater. 1)
          stream (OwnedDeflaterInputStream. (ByteArrayInputStream. (byte-array 0)) deflater)]
      (.close stream)
      (.close stream)
      (is (ended? deflater))))
  (testing "the Deflater is ended even when the underlying close fails"
    (let [deflater (Deflater. 1)
          stream (OwnedDeflaterInputStream. (failing-close-stream (byte-array 0)) deflater)]
      (is (thrown? IOException (.close stream)))
      (is (ended? deflater)))))

(deftest api-uses-owning-streams
  (let [original (str->bytes test-string)
        raw (raw-deflate original)]
    (testing "inflate of raw data returns a stream that owns its Inflater"
      (let [stream (inflate raw)]
        (is (instance? OwnedInflaterInputStream stream))
        (is (= test-string (bytes->str (force-byte-array stream))))))
    (testing "inflate of a raw InputStream returns a stream that owns its Inflater"
      (let [stream (inflate (ByteArrayInputStream. raw))]
        (is (instance? OwnedInflaterInputStream stream))
        (is (= test-string (bytes->str (force-byte-array stream))))))
    (testing "inflate-stream of raw data returns a stream that owns its Inflater"
      (let [stream (inflate-stream (ByteArrayInputStream. raw))]
        (is (instance? OwnedInflaterInputStream stream))
        (is (= test-string (bytes->str (force-byte-array stream))))))
    (testing "inflate of wrapped data returns a plain stream, which ends its own Inflater"
      (let [stream (inflate (deflate original))]
        (is (instance? InflaterInputStream stream))
        (is (not (instance? OwnedInflaterInputStream stream)))
        (is (= test-string (bytes->str (force-byte-array stream))))))
    (testing "deflate-stream with a level returns a stream that owns its Deflater"
      (let [stream (deflate-stream (ByteArrayInputStream. original) 9)]
        (is (instance? OwnedDeflaterInputStream stream))
        (is (= test-string (-> stream force-byte-array inflate force-byte-array bytes->str)))))
    (testing "deflate-stream without a level round-trips"
      (is (= test-string (-> (deflate-stream (ByteArrayInputStream. original))
                             force-byte-array inflate force-byte-array bytes->str))))))

(deftest deflate-with-level
  (testing "nil input returns nil, like the 1-arity"
    (is (nil? (deflate nil)))
    (is (nil? (deflate nil 9))))
  (testing "every level round-trips"
    (doseq [level [-1 0 1 5 9]]
      (is (= test-string (-> (str->bytes test-string)
                             (deflate level)
                             inflate force-byte-array bytes->str))
          (str "level " level))))
  (testing "an invalid level is rejected"
    (is (thrown? IllegalArgumentException (deflate (str->bytes test-string) 42)))))

(deftest large-payloads
  ;; Larger than every internal buffer (512 mark limit, 8192 copy buffer)
  (let [original (byte-array (map #(unchecked-byte (mod (* % 31) 251)) (range 100000)))
        same? (fn [^bytes b] (java.util.Arrays/equals ^bytes original b))]
    (testing "deflate / inflate"
      (is (same? (force-byte-array (inflate (deflate original)))))
      (is (same? (force-byte-array (inflate (deflate original 9)))))
      (is (same? (force-byte-array (inflate (raw-deflate original))))))
    (testing "gzip / gunzip"
      (is (same? (gunzip (gzip original))))
      (is (same? (force-byte-array (gunzip (ByteArrayInputStream. (gzip original)))))))
    (testing "empty input"
      (is (zero? (alength ^bytes (gunzip (gzip (byte-array 0))))))
      (is (zero? (alength (force-byte-array (inflate (deflate (byte-array 0))))))))))

(defn- dribbling-stream
  "A stream that hands out at most step bytes per read."
  ^InputStream [^bytes data step]
  (let [pos (atom 0)]
    (proxy [InputStream] []
      (read
        ([] (throw (UnsupportedOperationException.)))
        ([^bytes buf off len]
         (let [p (long @pos)
               n (min (long len) (long step) (- (alength data) p))]
           (if (pos? n)
             (do (System/arraycopy data (int p) buf (int off) (int n))
                 (swap! pos + n)
                 (int n))
             (int -1))))))))

(deftest force-byte-array-sizes
  ;; Sizes around every chunk boundary of the collector (8192 doubling up to
  ;; 1 MiB), read both in large and in awkwardly small pieces.
  (let [rnd (java.util.Random. 11)]
    (doseq [n [0 1 8191 8192 8193 24575 24576 24577 57343 57344 57345
               1000000 2088960 2088961 3137536 3137537 5000000]
            step (if (< n 100000) [1 7 8192 100000] [4099 10000000])]
      (let [data (byte-array n)]
        (.nextBytes rnd data)
        (is (java.util.Arrays/equals data (force-byte-array (dribbling-stream data step)))
            (str "size " n " step " step))))))

(defn- reentrant-stream
  "A stream whose read fills the caller's buffer and then, before returning,
   calls back into the library on the same thread - as a stream that decodes
   compressed frames on the fly would."
  ^InputStream [^bytes data nested-call]
  (let [pos (atom 0)]
    (proxy [InputStream] []
      (read
        ([] (throw (UnsupportedOperationException.)))
        ([^bytes buf off len]
         (let [p (long @pos)
               n (min (long len) (- (alength data) p))]
           (if (pos? n)
             (do (System/arraycopy data (int p) buf (int off) (int n))
                 (swap! pos + n)
                 (nested-call)
                 (int n))
             (int -1))))))))

(deftest reentrant-reads-do-not-corrupt-output
  ;; The buffer handed to a caller-supplied stream must not be shared with a
  ;; nested call made from inside that stream's read.
  (let [original (byte-array (map #(unchecked-byte (mod (* % 31) 251)) (range 20000)))
        other (byte-array 20000 (byte 0x55))
        other-gz (gzip other)
        other-deflated (deflate other)
        same? (fn [^bytes b] (java.util.Arrays/equals ^bytes original b))]
    (testing "nested gunzip"
      (is (same? (force-byte-array (reentrant-stream original #(gunzip other-gz))))))
    (testing "nested deflate"
      (is (same? (force-byte-array (reentrant-stream original #(deflate other))))))
    (testing "nested force-byte-array of inflate"
      (is (same? (force-byte-array
                   (reentrant-stream original
                                     #(force-byte-array (inflate other-deflated)))))))))
