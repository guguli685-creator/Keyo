package com.jamie.passvault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import java.util.concurrent.TimeUnit;

/** 自动更新：每天后台查一次最新版，有新版先自动下载好
 *  （开关默认开，设置→关于可关），校验通过再发通知，
 *  点通知直接安装。同一版本只通知一次。只读公开版本信息，
 *  只下载官方 APK，不上传任何库内容。 */
public class UpdateJobService extends JobService {
    static final int JOB_ID = 7201;
    static final String CHANNEL_ID = "keyo_updates";
    static final String PREFS = "keyo_update";

    static void schedule(Context ctx) {
        try {
            JobScheduler scheduler = (JobScheduler) ctx.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(ctx, UpdateJobService.class))
                    .setPeriodic(TimeUnit.HOURS.toMillis(24),
                            TimeUnit.HOURS.toMillis(6))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build();
            scheduler.schedule(job);
        } catch (Exception ignored) {
            // 调度失败不影响使用，打开应用时还会自动检查
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            boolean retry = false;
            try {
                UpdateCheck.Result result = UpdateCheck.fetchLatest(this);
                if (!result.error.isEmpty()) {
                    retry = true;
                } else if (result.newer) {
                    SharedPreferences prefs = getSharedPreferences(
                            PREFS, Context.MODE_PRIVATE);
                    java.io.File ready = null;
                    if (UpdateDownloader.autoDownloadOn(this)) {
                        // 软件自己监控查找：发现新版先自动下载好
                        UpdateDownloader.Outcome outcome =
                                UpdateDownloader.download(this, result, null);
                        ready = outcome.file;
                    }
                    if (ready != null) {
                        if (!result.tag.equals(prefs.getString(
                                "ready_notified_tag", ""))) {
                            if (notifyReady(result, ready)) {
                                prefs.edit().putString(
                                        "ready_notified_tag", result.tag)
                                        .apply();
                            }
                        }
                    } else if (!result.tag.equals(
                            prefs.getString("notified_tag", ""))) {
                        if (notifyUpdate(result)) {
                            prefs.edit().putString("notified_tag", result.tag)
                                    .apply();
                        }
                    }
                }
            } catch (Exception ignored) {
                retry = true;
            } finally {
                jobFinished(params, retry);
            }
        }, "keyo-update-check").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        return true;
    }

    private boolean notifyUpdate(UpdateCheck.Result result) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager manager = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Keyo 软件更新",
                    NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("有新版本时提醒下载");
            manager.createNotificationChannel(channel);
        }
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(result.url));
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(this, 7202, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setSmallIcon(R.drawable.ic_keyo_mark)
                .setContentTitle("Keyo 有新版本 " + result.tag)
                .setContentText("点按前往下载更新")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build();
        manager.notify(7203, notification);
        return true;
    }

    /** 下载好并校验通过：通知点按直接拉起系统安装界面。 */
    private boolean notifyReady(UpdateCheck.Result result,
            java.io.File apk) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager manager = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Keyo 软件更新",
                    NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("有新版本时提醒下载");
            manager.createNotificationChannel(channel);
        }
        Intent install = UpdateDownloader.installIntent(this, apk);
        PendingIntent pending = PendingIntent.getActivity(this, 7204,
                install, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setSmallIcon(R.drawable.ic_keyo_mark)
                .setContentTitle("Keyo 新版本 " + result.tag + " 已下载")
                .setContentText("点按安装更新")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build();
        manager.notify(7203, notification);
        return true;
    }
}
