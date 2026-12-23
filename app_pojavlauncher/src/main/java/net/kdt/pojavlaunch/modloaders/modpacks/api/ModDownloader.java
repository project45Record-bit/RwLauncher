package net.kdt.pojavlaunch.modloaders.modpacks.api;

import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Downloads artifacts without ever exposing a partial file at the destination path. */
public class ModDownloader {
    private static final ThreadLocal<byte[]> sThreadLocalBuffer = new ThreadLocal<>();
    private final ThreadPoolExecutor mDownloadPool = new ThreadPoolExecutor(4, 4, 100,
            TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
    private final AtomicBoolean mTerminator = new AtomicBoolean(false);
    private final AtomicLong mDownloadSize = new AtomicLong(0);
    private final AtomicLong mTotalSize = new AtomicLong(0);
    private final Object mExceptionSyncPoint = new Object();
    private final File mDestinationDirectory;
    private final boolean mUseFileCount;
    private IOException mFirstIOException;

    public ModDownloader(File destinationDirectory) {
        this(destinationDirectory, false);
    }

    public ModDownloader(File destinationDirectory, boolean useFileCount) {
        if (destinationDirectory == null) throw new IllegalArgumentException("Destination directory is required");
        // DiscardPolicy silently dropped work and made an incomplete install look successful.
        mDownloadPool.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        this.mDestinationDirectory = destinationDirectory;
        this.mUseFileCount = useFileCount;
    }

    private File destination(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) {
            throw new IllegalArgumentException("Invalid download path: " + relativePath);
        }
        String normalized = relativePath.replace('\\', '/');
        if (new File(relativePath).isAbsolute() || normalized.startsWith("/")
                || normalized.equals("..") || normalized.contains("/../")
                || normalized.startsWith("../") || normalized.endsWith("/..")
                || normalized.contains("\0")) {
            throw new IllegalArgumentException("Download path escapes the destination: " + relativePath);
        }
        try {
            File root = mDestinationDirectory.getCanonicalFile();
            File target = new File(root, normalized).getCanonicalFile();
            String rootPath = root.getPath().endsWith(File.separator)
                    ? root.getPath() : root.getPath() + File.separator;
            if (!target.getPath().startsWith(rootPath)) {
                throw new IllegalArgumentException("Download path escapes the destination: " + relativePath);
            }
            return target;
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not resolve download path: " + relativePath, e);
        }
    }

    private void checkActive() {
        if (mTerminator.get() || mDownloadPool.isShutdown()) {
            throw new IllegalStateException("Download pool is already finished");
        }
    }

    /**
     * Submit a legacy download. In file-count mode its integer argument is only a
     * progress unit; use the long overload when the actual byte size is available.
     */
    public void submitDownload(int fileSize, String relativePath, @Nullable String downloadHash, String... url) {
        submitDownloadInternal(fileSize, relativePath, downloadHash, !mUseFileCount, url);
    }

    /** Submit a download with an explicit byte size, including file-count mode. */
    public void submitDownload(long expectedSize, String relativePath, @Nullable String downloadHash, String... url) {
        submitDownloadInternal(expectedSize, relativePath, downloadHash, true, url);
    }

    private void submitDownloadInternal(long expectedSize, String relativePath,
                                        @Nullable String downloadHash, boolean sizeKnown, String... url) {
        checkActive();
        File target = destination(relativePath);
        mTotalSize.addAndGet(mUseFileCount ? 1 : Math.max(0, expectedSize));
        try {
            mDownloadPool.execute(new DownloadTask(url, target, downloadHash, sizeKnown ? expectedSize : -1));
        } catch (RuntimeException e) {
            mTotalSize.addAndGet(mUseFileCount ? -1 : -Math.max(0, expectedSize));
            throw e;
        }
    }

    public void submitDownload(FileInfoProvider infoProvider) {
        if (!mUseFileCount) {
            throw new RuntimeException("This method can only be used in a file-counting ModDownloader");
        }
        if (infoProvider == null) throw new IllegalArgumentException("File info provider is required");
        checkActive();
        mTotalSize.incrementAndGet();
        try {
            mDownloadPool.execute(new FileInfoQueryTask(infoProvider));
        } catch (RuntimeException e) {
            mTotalSize.decrementAndGet();
            throw e;
        }
    }

    /** Request cancellation of queued and active downloads. */
    public void cancel() {
        mTerminator.set(true);
        mDownloadPool.shutdownNow();
        synchronized (mExceptionSyncPoint) {
            if (mFirstIOException == null) {
                mFirstIOException = new InterruptedIOException("Download cancelled");
            }
            mExceptionSyncPoint.notifyAll();
        }
    }

    public void awaitFinish(@Nullable Tools.DownloaderFeedback feedback) throws IOException {
        mDownloadPool.shutdown();
        boolean interrupted = false;
        while (!mDownloadPool.isTerminated()) {
            try {
                mDownloadPool.awaitTermination(20, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // Clear the status while waiting so the pool can actually terminate.
                interrupted = true;
                mDownloadPool.shutdownNow();
            }
            if (mTerminator.get()) mDownloadPool.shutdownNow();
            if (!interrupted && feedback != null) {
                feedback.updateProgress(progress(mDownloadSize.get()), progress(mTotalSize.get()));
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Download interrupted");
        }

        IOException failure;
        synchronized (mExceptionSyncPoint) {
            failure = mFirstIOException;
        }
        if (failure != null) throw failure;
        if (mTerminator.get()) throw new InterruptedIOException("Download cancelled");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Download interrupted");
        if (feedback != null) {
            feedback.updateProgress(progress(mDownloadSize.get()), progress(mTotalSize.get()));
        }
    }

    private static int progress(long value) {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, value));
    }

    private static byte[] getThreadLocalBuffer() {
        byte[] buffer = sThreadLocalBuffer.get();
        if (buffer != null) return buffer;
        buffer = new byte[8192];
        sThreadLocalBuffer.set(buffer);
        return buffer;
    }

    private void downloadFailed(IOException exception) {
        if (exception == null) exception = new IOException("Download failed");
        synchronized (mExceptionSyncPoint) {
            if (mFirstIOException == null) mFirstIOException = exception;
            mExceptionSyncPoint.notifyAll();
        }
        mTerminator.set(true);
        mDownloadPool.shutdownNow();
    }

    class FileInfoQueryTask implements Runnable {
        private final FileInfoProvider mFileInfoProvider;

        FileInfoQueryTask(FileInfoProvider fileInfoProvider) {
            this.mFileInfoProvider = fileInfoProvider;
        }

        @Override
        public void run() {
            if (mTerminator.get()) return;
            try {
                FileInfo fileInfo = mFileInfoProvider.getFileInfo();
                if (fileInfo == null) {
                    // Optional CurseForge entries can be absent. Count them as processed,
                    // but never create a destination file for them.
                    mDownloadSize.incrementAndGet();
                    return;
                }
                new DownloadTask(new String[]{fileInfo.url}, destination(fileInfo.relativePath),
                        fileInfo.sha1, fileInfo.size).run();
            } catch (IOException e) {
                downloadFailed(e);
            } catch (RuntimeException e) {
                downloadFailed(new IOException("Could not resolve mod download", e));
            }
        }
    }

    class DownloadTask implements Runnable, Tools.DownloaderFeedback {
        private final String[] mDownloadUrls;
        private final File mDestination;
        private final String mSha1;
        private final long mExpectedSize;
        private long last = 0;
        private boolean counted = false;

        DownloadTask(String[] downloadUrls, File downloadDestination, String downloadHash, long expectedSize) {
            this.mDownloadUrls = downloadUrls == null ? new String[0] : downloadUrls;
            this.mDestination = downloadDestination;
            this.mSha1 = downloadHash;
            this.mExpectedSize = expectedSize;
        }

        @Override
        public void run() {
            try {
                runInternal();
            } catch (RuntimeException e) {
                downloadFailed(new IOException("Could not download " + mDestination.getName(), e));
            }
        }

        private void runInternal() {
            if (mTerminator.get()) return;
            if (DownloadUtils.isValidDownload(mDestination, mSha1, mExpectedSize)) {
                markCompleted();
                return;
            }
            IOException failure = null;
            for (String sourceUrl : mDownloadUrls) {
                if (mTerminator.get()) break;
                if (sourceUrl == null || sourceUrl.isEmpty()) continue;
                failure = tryDownload(sourceUrl);
                if (failure == null) {
                    markCompleted();
                    return;
                }
                if (failure instanceof InterruptedIOException || mTerminator.get()) break;
            }
            if (failure == null) {
                failure = new IOException("No download URL supplied for " + mDestination.getName());
            }
            // Do not leave an invalid artifact which a later install/list operation could
            // mistake for a completed mod or library.
            if (mDestination.exists() && !DownloadUtils.isValidDownload(mDestination, mSha1, mExpectedSize)
                    && !mDestination.delete()) {
                failure.addSuppressed(new IOException("Could not remove invalid download " + mDestination));
            }
            downloadFailed(failure);
        }

        private void markCompleted() {
            if (counted) return;
            counted = true;
            if (mUseFileCount) {
                mDownloadSize.incrementAndGet();
                return;
            }
            long target = mExpectedSize > 0 ? mExpectedSize : mDestination.length();
            if (target > 0) {
                // Correct any short/over-reported byte count from the final chunk.
                mDownloadSize.addAndGet(target - last);
                last = target;
            }
        }

        private IOException tryDownload(String sourceUrl) {
            IOException exception = null;
            for (int attempt = 0; attempt < 5; attempt++) {
                if (mTerminator.get()) return new InterruptedIOException("Download cancelled");
                try {
                    DownloadUtils.downloadFileVerified(sourceUrl, mDestination, mSha1, mExpectedSize,
                            getThreadLocalBuffer(), this);
                    return null;
                } catch (InterruptedIOException e) {
                    resetProgress();
                    return e;
                } catch (IOException e) {
                    exception = e;
                }
                resetProgress();
            }
            return exception == null ? new IOException("Download failed for " + sourceUrl) : exception;
        }

        private void resetProgress() {
            if (!mUseFileCount && last != 0) {
                mDownloadSize.addAndGet(-last);
                last = 0;
            }
        }

        @Override
        public void updateProgress(int curr, int max) {
            if (mUseFileCount) return;
            long current = Math.max(0, curr);
            if (current < last) {
                mDownloadSize.addAndGet(-last);
                last = 0;
            }
            long delta = current - last;
            if (delta > 0) mDownloadSize.addAndGet(delta);
            last = current;
        }
    }

    public static class FileInfo {
        public final String url;
        public final String relativePath;
        public final String sha1;
        public final long size;

        public FileInfo(String url, String relativePath, @Nullable String sha1) {
            this(url, relativePath, sha1, -1);
        }

        public FileInfo(String url, String relativePath, @Nullable String sha1, long size) {
            this.url = url;
            this.relativePath = relativePath;
            this.sha1 = sha1;
            this.size = size;
        }
    }

    public interface FileInfoProvider {
        FileInfo getFileInfo() throws IOException;
    }
}
