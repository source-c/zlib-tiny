(ns zlib-tiny.core
  (:import (java.util.zip InflaterInputStream
                          Inflater
                          GZIPInputStream
                          GZIPOutputStream
                          DeflaterInputStream
                          Deflater
                          ZipException
                          CRC32
                          Adler32)
           (zlib_tiny CRC32C CRC64
                      OwnedInflaterInputStream
                      OwnedDeflaterInputStream)
           (java.security MessageDigest)
           (java.util ArrayList)
           (java.io ByteArrayInputStream
                    ByteArrayOutputStream
                    BufferedInputStream
                    InputStream)))

(def ^:private ^:const STREAM_MARK_LIMIT 512)
(def ^:private ^:const DEFAULT_BUFFER_SIZE 8192)
;; read-all doubles its chunks up to this size, which bounds the memory that
;; can be allocated but left unused
(def ^:private ^:const MAX_CHUNK_SIZE 1048576)

(def ^:private ^ThreadLocal buffer-pool
  (proxy [ThreadLocal] []
    (initialValue []
      (byte-array DEFAULT_BUFFER_SIZE))))

(defn- get-buffer
  "Gets a reusable buffer from the thread-local pool"
  []
  (.get buffer-pool))

(defn- read-all
  "Reads the stream to its end and returns everything as a byte array.
   Does not close the stream."
  ^bytes [^InputStream in]
  ;; Same scheme as commons-io's toByteArray: the data is collected in chunks
  ;; that are never reallocated, then copied once into an array of the exact
  ;; size. The stream reads straight into the chunks, so there is no scratch
  ;; buffer either.
  ;; The chunks are private, not the thread-local buffer: the stream is
  ;; caller-supplied and its read may call back into this library on the same
  ;; thread, which would overwrite a shared buffer while it is being filled.
  (let [full (ArrayList.)]
    (loop [^bytes chunk (byte-array DEFAULT_BUFFER_SIZE)
           pos 0
           total 0]
      (let [size (alength chunk)
            n (.read in chunk pos (- size pos))]
        (if (neg? n)
          (let [out (byte-array total)
                tail (loop [i 0 off 0]
                       (if (< i (.size full))
                         (let [^bytes c (.get full i)]
                           (System/arraycopy c 0 out off (alength c))
                           (recur (inc i) (+ off (alength c))))
                         off))]
            (System/arraycopy chunk 0 out tail pos)
            out)
          (let [pos (+ pos n)
                total (+ total n)]
            (if (< pos size)
              (recur chunk pos total)
              (do (.add full chunk)
                  (recur (byte-array (min MAX_CHUNK_SIZE (* 2 size))) 0 total)))))))))

(defn- auto-inflater-stream
  "Returns an InflaterInputStream over the given stream, detecting whether the
   data is zlib-wrapped or raw deflate. Closing the returned stream releases
   its Inflater in both cases."
  ^InflaterInputStream [^InputStream input-stream]
  ;; This weirdness is because we don't know about what kind of deflation
  ;; sender using, so we try one way, then if that doesn't work, reset and
  ;; try the other way
  (let [stream (BufferedInputStream. input-stream)
        _ (.mark stream STREAM_MARK_LIMIT)
        probe-inflater (Inflater.)
        readable? (try
                    (.read (InflaterInputStream. stream probe-inflater))
                    true
                    (catch ZipException _ false)
                    (finally (.end probe-inflater)))]
    (.reset stream)
    (if readable?
      ;; the stream creates this Inflater itself and ends it on close
      (InflaterInputStream. stream)
      ;; a supplied Inflater is not ended by the JDK stream, so own it
      (OwnedInflaterInputStream. stream (Inflater. true)))))

(defn str->bytes
  "Returns the encoding's bytes corresponding to the given string. If no
  encoding is specified, UTF-8 is used."
  [^String s & [^String encoding]]
  (.getBytes s ^String (or encoding "UTF-8")))

(defn bytes->str
  "Returns the String corresponding to the given encoding's decoding of the
  given bytes. If no encoding is specified, UTF-8 is used."
  [^bytes b & [^String encoding]]
  (String. b ^String (or encoding "UTF-8")))

(defn gunzip
  "Returns a gunzip'd version of the given byte array."
  [b]
  (when b
    (cond
      (instance? InputStream b)
      (GZIPInputStream. b)
      :else
      (with-open [in (GZIPInputStream. (ByteArrayInputStream. b))]
        (read-all in)))))

(defn gzip
  "Returns a gzip'd version of the given byte array."
  [b]
  (when b
    (let [baos (ByteArrayOutputStream.)
          gos (GZIPOutputStream. baos ^int DEFAULT_BUFFER_SIZE)
          buffer (get-buffer)
          bis (ByteArrayInputStream. b)]
      (loop []
        (let [n (.read bis buffer 0 DEFAULT_BUFFER_SIZE)]
          (when (pos? n)
            (.write gos buffer 0 n)
            (recur))))
      (.close gos)
      (.toByteArray baos))))

(defn force-byte-array
  "force b as byte array if it is an InputStream, also close the stream"
  ^bytes [b]
  (if (instance? InputStream b)
    (try (read-all b)
         (finally (.close ^InputStream b)))
    b))

(defn inflate
  "Returns a zlib inflate'd version of the given byte array or InputStream.
   The result is an InputStream; close it (or pass it to force-byte-array)
   to release its native resources."
  [b]
  (when b
    (auto-inflater-stream (if (instance? InputStream b)
                            b
                            (ByteArrayInputStream. b)))))

(defn deflate
  "Returns deflate'd version of the given byte array."
  ([b]
   (when b
     (with-open [in (DeflaterInputStream. (ByteArrayInputStream. b))]
       (read-all in))))
  ([b level]
   (when b
     (with-open [in (OwnedDeflaterInputStream. (ByteArrayInputStream. b)
                                               (Deflater. level))]
       (read-all in)))))

(comment "ZLib Example"
         (bytes->str (force-byte-array (inflate (deflate (str->bytes "test it!"))))))
(comment "GZip Example"
         (bytes->str (gunzip (gzip (str->bytes "test it!")))))

(defmacro wrap-crc [impl b]
  `(let [o# (new ~impl)]
     (.update o# ~b)
     (.getValue o#)))

(defn crc32
  ^Long [^bytes b]
  (wrap-crc CRC32 b))

(defn crc32c
  ^Long [^bytes b]
  (wrap-crc CRC32C b))

(defn crc32c-accelerated?
  "Returns true if CRC32C is using JDK hardware acceleration (Java 9+).
   Useful for diagnostics and performance testing."
  []
  (CRC32C/isHardwareAccelerated))

(defn adler32
  ^Long [^bytes b]
  (wrap-crc Adler32 b))

(defn crc64
  ^Long [^bytes b]
  (wrap-crc CRC64 b))

(defmacro wrap-digest [algn b]
  `(let [o# ^MessageDigest (MessageDigest/getInstance ~algn)]
     (.update o# ~b)
     (.digest o#)))

(defn md5
  ^bytes [^bytes b]
  (wrap-digest "MD5" b))


(defn sha-1
  ^bytes [^bytes b]
  (wrap-digest "SHA-1" b))

(defn sha-256
  ^bytes [^bytes b]
  (wrap-digest "SHA-256" b))

(defn sha-384
  ^bytes [^bytes b]
  (wrap-digest "SHA-384" b))

(defn sha-512
  ^bytes [^bytes b]
  (wrap-digest "SHA-512" b))

;; Streaming API for large data

(defn deflate-stream
  "Returns a DeflaterInputStream for streaming deflation.
   Useful for large files that shouldn't be loaded entirely into memory.
   Closing the returned stream releases its Deflater."
  ([^InputStream input-stream]
   (DeflaterInputStream. input-stream))
  ([^InputStream input-stream level]
   (OwnedDeflaterInputStream. input-stream (Deflater. level))))

(defn inflate-stream
  "Returns an InflaterInputStream for streaming inflation.
   Useful for large files that shouldn't be loaded entirely into memory.
   Closing the returned stream releases its Inflater."
  [^InputStream input-stream]
  (auto-inflater-stream input-stream))

(defn gzip-stream
  "Returns a GZIPOutputStream for streaming gzip compression.
   Useful for large files that shouldn't be loaded entirely into memory."
  ^GZIPOutputStream
  ([^java.io.OutputStream output-stream]
   (GZIPOutputStream. output-stream ^int DEFAULT_BUFFER_SIZE))
  ([^java.io.OutputStream output-stream ^Integer buffer-size]
   (GZIPOutputStream. output-stream ^int buffer-size)))

(defn gunzip-stream
  "Returns a GZIPInputStream for streaming gzip decompression.
   Useful for large files that shouldn't be loaded entirely into memory."
  ([^InputStream input-stream]
   (GZIPInputStream. input-stream ^int DEFAULT_BUFFER_SIZE))
  ([^InputStream input-stream buffer-size]
   (GZIPInputStream. input-stream ^int buffer-size)))

(defn copy-compress
  "Copies data from input-stream to output-stream with compression.
   Returns the number of uncompressed bytes read from input-stream.
   Closes the compressing stream, and with it output-stream."
  ^long [^InputStream input-stream ^java.io.OutputStream output-stream compress-fn]
  (let [^java.io.OutputStream compressed-stream (compress-fn output-stream)
        ^bytes buffer (get-buffer)]
    (try
      (loop [total (long 0)]
        (let [n (.read input-stream buffer 0 DEFAULT_BUFFER_SIZE)]
          (if (pos? n)
            (do
              (.write compressed-stream buffer 0 n)
              (recur (+ total n)))
            total)))
      (finally
        (.close compressed-stream)))))

(defn copy-decompress
  "Copies data from input-stream to output-stream with decompression.
   Returns the number of decompressed bytes written to output-stream.
   Closes the decompressing stream, and with it input-stream."
  ^long [^InputStream input-stream ^java.io.OutputStream output-stream decompress-fn]
  (let [^InputStream decompressed-stream (decompress-fn input-stream)
        ^bytes buffer (get-buffer)]
    (try
      (loop [total (long 0)]
        (let [n (.read decompressed-stream buffer 0 DEFAULT_BUFFER_SIZE)]
          (if (pos? n)
            (do
              (.write output-stream buffer 0 n)
              (recur (+ total n)))
            total)))
      (finally
        (.close decompressed-stream)))))
