(ns zlib-tiny.utils-test
  (:require [clojure.test :refer :all]
            [zlib-tiny.utils :refer :all]))

(def all-bytes (byte-array (map unchecked-byte (range 256))))

(deftest hexlify-test
  (testing "known values"
    (is (= "" (hexlify (byte-array 0))))
    (is (= "00" (hexlify (byte-array [0]))))
    (is (= "007f80ff" (hexlify (byte-array (map unchecked-byte [0 127 128 255])))))
    (is (= "313233343536373839" (hexlify (.getBytes "123456789")))))
  (testing "every byte value matches String/format"
    (is (= (apply str (map #(format "%02x" %) all-bytes))
           (hexlify all-bytes))))
  (testing "nil and plain sequences of bytes are still accepted"
    (is (= "" (hexlify nil)))
    (is (= "" (hexlify [])))
    (is (= "0aff" (hexlify [(byte 10) (byte -1)]))))
  (testing "legacy form: sequences of other numbers are formatted as before 0.7.0"
    (is (= "0a7f00" (hexlify [10 127 0])))
    (is (= "0102" (hexlify (list (int 1) (int 2)))))
    (is (= "ff" (hexlify [255])))
    (is (= "100" (hexlify [256])))
    (is (= "ffffffffffffffff" (hexlify [-1])))
    (is (thrown? java.util.IllegalFormatException (hexlify "ab")))))

(deftest unhexlify-test
  (testing "round trip"
    (is (java.util.Arrays/equals ^bytes all-bytes (unhexlify (hexlify all-bytes))))
    (is (zero? (alength (unhexlify ""))))
    (is (zero? (alength (unhexlify nil)))))
  (testing "upper and mixed case"
    (is (= "deadbeef" (hexlify (unhexlify "DEADBEEF"))))
    (is (= "deadbeef" (hexlify (unhexlify "DeAdBeEf")))))
  (testing "sequences of characters and other CharSequences are still accepted"
    (is (= "0aff" (hexlify (unhexlify (seq "0aff")))))
    (is (= "0aff" (hexlify (unhexlify [\0 \a \F \f]))))
    (is (= "0aff" (hexlify (unhexlify (map identity "0aff")))))
    (is (= "0aff" (hexlify (unhexlify (StringBuilder. "0aff")))))
    (is (zero? (alength (unhexlify ())))))
  (testing "char arrays and Java collections of characters are still accepted"
    (is (= "0aff" (hexlify (unhexlify (char-array "0aff")))))
    (is (= "0aff" (hexlify (unhexlify (java.util.ArrayList. [\0 \a \f \f])))))
    (is (zero? (alength (unhexlify (char-array 0)))))
    (is (thrown? NumberFormatException (unhexlify (char-array "abc")))))
  (testing "something that is not text or a collection is rejected, as before"
    (is (thrown? IllegalArgumentException (unhexlify 1234))))
  (testing "an odd number of characters is rejected instead of truncated"
    (is (thrown? IllegalArgumentException (unhexlify "abc")))
    (is (thrown? IllegalArgumentException (unhexlify "a")))
    (is (thrown? IllegalArgumentException (unhexlify (seq "abc")))))
  (testing "odd length is a NumberFormatException, so handlers written for the
            old parseInt-based version still catch it"
    (is (thrown? NumberFormatException (unhexlify "abc")))
    (is (thrown? NumberFormatException (unhexlify "ab cd"))))
  (testing "leading and trailing whitespace is ignored"
    (is (= "0a" (hexlify (unhexlify "0a\n"))))
    (is (= "0aff" (hexlify (unhexlify " \t0aff \r\n"))))
    (is (= "0aff" (hexlify (unhexlify (seq "0aff\n")))))
    (is (zero? (alength (unhexlify " \n"))))
    (is (thrown? NumberFormatException (unhexlify "abc\n")))
    (is (thrown? NumberFormatException (unhexlify "0a\n0b"))))
  (testing "legacy form: a sign followed by one digit, as before 0.7.0"
    (is (= "0f" (hexlify (unhexlify "+f"))))
    (is (= "f1" (hexlify (unhexlify "-f"))))
    (is (= "00" (hexlify (unhexlify "-0"))))
    (is (= "0a0ff1ff" (hexlify (unhexlify "0a+F-fff"))))
    (is (thrown? NumberFormatException (unhexlify "f+")))
    (is (thrown? NumberFormatException (unhexlify "++")))
    (is (thrown? NumberFormatException (unhexlify "+-")))
    (is (thrown? NumberFormatException (unhexlify "-g")))
    (is (thrown? NumberFormatException (unhexlify "+"))))
  (testing "non-hex characters are rejected"
    (is (thrown? NumberFormatException (unhexlify "zz")))
    (is (thrown? NumberFormatException (unhexlify "0g")))
    (is (thrown? NumberFormatException (unhexlify "ab c d")))
    (is (thrown? NumberFormatException (unhexlify (seq "zz"))))))
