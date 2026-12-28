package dev.ytosko.smsorted.data

import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * The locked file around a backup.
 *
 * Header: "SMSORTED", version (1 byte), PBKDF2 rounds (4), salt (16), password check (16), CRC32 of all that (4).
 * Then chunks of 64 KB, each sealed with AES-256-GCM. Only the last one may be shorter.
 * A chunk's nonce is its number plus a "last chunk" flag, and the header is authenticated with every chunk. A chunk that is
 * missing, moved, changed or from another file therefore fails to open, and so does a file that ends too early.
 * The salt is new for every file, so the key is too, and a nonce is never used twice with one key.
 */

enum class Problem { WRONG_PASSWORD, DAMAGED, NOT_A_BACKUP, TOO_NEW, NOT_DEFAULT, FAILED }

class BackupProblem(val kind: Problem, cause: Throwable? = null) : Exception(kind.name, cause)

private val MAGIC = "SMSORTED".toByteArray(Charsets.US_ASCII)
private const val VERSION: Byte = 1
private const val SALT = 16
private const val CHECK = 16
private const val ROUNDS = 600_000
/** Never weaker than promised, and never so slow that a strange file could freeze the app. */
private val ACCEPTED_ROUNDS = 310_000..5_000_000
private const val CHUNK = 64 * 1024
private const val TAG = 16
internal const val SEALED_CHUNK = CHUNK + TAG
internal val HEADER_SIZE = MAGIC.size + 1 + 4 + SALT + CHECK + 4

/** The key for one file, with the header that belongs to it. */
internal class FileLock private constructor(private val key: SecretKeySpec, val header: ByteArray) {
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    fun run(mode: Int, number: Long, last: Boolean, data: ByteArray, size: Int): ByteArray {
        val nonce = ByteBuffer.allocate(12).putInt(if (last) 1 else 0).putLong(number).array()
        cipher.init(mode, key, GCMParameterSpec(TAG * 8, nonce))
        cipher.updateAAD(header)
        // One call for the whole chunk: nothing comes out unless the chunk is genuine.
        return cipher.doFinal(data, 0, size)
    }

    /** Reads past the header, and tells whether it is this one. */
    fun isAtStartOf(file: InputStream): Boolean = ByteArray(HEADER_SIZE).let { file.fill(it, 0) == HEADER_SIZE && it.contentEquals(header) }

    companion object {
        /** Makes a new lock. The password is wiped. */
        fun create(password: CharArray): FileLock {
            val salt = ByteArray(SALT).also { SecureRandom().nextBytes(it) }
            val (key, check) = derive(password, salt, ROUNDS)
            val header = ByteBuffer.allocate(HEADER_SIZE).put(MAGIC).put(VERSION).putInt(ROUNDS).put(salt).put(check)
            return FileLock(key, header.putInt(crc(header.array())).array())
        }

        /** Reads the header and checks the password. The password is wiped. */
        fun open(from: InputStream, password: CharArray): FileLock {
            val bytes = ByteArray(HEADER_SIZE)
            val size = from.fill(bytes, 0)
            if (size <= MAGIC.size || !bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) throw BackupProblem(Problem.NOT_A_BACKUP)
            val header = ByteBuffer.wrap(bytes, MAGIC.size, HEADER_SIZE - MAGIC.size)
            if (header.get() > VERSION) throw BackupProblem(Problem.TOO_NEW)
            val rounds = header.getInt()
            val salt = ByteArray(SALT).also { header.get(it) }
            val check = ByteArray(CHECK).also { header.get(it) }
            if (size < HEADER_SIZE || header.getInt() != crc(bytes) || bytes[MAGIC.size] != VERSION || rounds !in ACCEPTED_ROUNDS) throw BackupProblem(Problem.DAMAGED)
            val (key, expected) = derive(password, salt, rounds)
            if (!MessageDigest.isEqual(check, expected)) throw BackupProblem(Problem.WRONG_PASSWORD)
            return FileLock(key, bytes)
        }

        private fun crc(header: ByteArray) = CRC32().apply { update(header, 0, HEADER_SIZE - 4) }.value.toInt()

        /** The slow step that makes guessing passwords expensive, then one value for the key and one to check the password with. */
        private fun derive(password: CharArray, salt: ByteArray, rounds: Int): Pair<SecretKeySpec, ByteArray> {
            val spec = PBEKeySpec(password, salt, rounds, 256)
            try {
                val master = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
                val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(master, "HmacSHA256")) }
                master.fill(0)
                return SecretKeySpec(mac.doFinal("key".toByteArray()), "AES") to mac.doFinal("check".toByteArray()).copyOf(CHECK)
            } finally {
                spec.clearPassword()
                password.fill('\u0000')
            }
        }
    }
}

/** Fills the array as far as the stream allows and returns how much it holds. */
private fun InputStream.fill(bytes: ByteArray, from: Int): Int {
    var size = from
    while (size < bytes.size) {
        val read = read(bytes, size, bytes.size - size)
        if (read < 0) break
        size += read
    }
    return size
}

/** Seals what is written to it. Only [finish] writes the last chunk, so a backup that stopped halfway never looks whole. */
internal class SealingStream(private val to: OutputStream, private val lock: FileLock) : OutputStream() {
    private val chunk = ByteArray(CHUNK)
    private var used = 0
    private var number = 0L

    init { to.write(lock.header) }

    override fun write(b: Int) {
        if (used == CHUNK) seal(last = false)
        chunk[used++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        var at = off
        while (at < off + len) {
            if (used == CHUNK) seal(last = false)
            val size = minOf(CHUNK - used, off + len - at)
            b.copyInto(chunk, used, at, at + size)
            used += size
            at += size
        }
    }

    fun finish() {
        seal(last = true)
        to.flush()
    }

    private fun seal(last: Boolean) {
        to.write(lock.run(Cipher.ENCRYPT_MODE, number++, last, chunk, used))
        used = 0
    }
}

/** Gives back only what has been proven genuine. The stream must stand right after the header. */
internal class OpeningStream(private val from: InputStream, private val lock: FileLock) : InputStream() {
    /** One byte more than a chunk, which tells whether another chunk follows. */
    private val sealed = ByteArray(SEALED_CHUNK + 1)
    private var held = 0
    private var chunk = ByteArray(0)
    private var at = 0
    private var number = 0L
    private var last = false

    override fun read(): Int = if (ready()) chunk[at++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!ready()) return -1
        val size = minOf(len, chunk.size - at)
        chunk.copyInto(b, off, at, at + size)
        at += size
        return size
    }

    private fun ready(): Boolean {
        while (at == chunk.size) {
            if (last) return false
            held = from.fill(sealed, held)
            last = held < sealed.size
            val size = minOf(held, SEALED_CHUNK)
            chunk = try {
                lock.run(Cipher.DECRYPT_MODE, number++, last, sealed, size)
            } catch (e: GeneralSecurityException) {
                throw BackupProblem(Problem.DAMAGED, e)
            }
            at = 0
            if (last) held = 0 else { sealed[0] = sealed[SEALED_CHUNK]; held = 1 }
        }
        return true
    }
}
