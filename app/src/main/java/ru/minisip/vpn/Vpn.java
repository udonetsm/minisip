package ru.minisip.vpn;

import android.content.Context;

import ru.minisip.log.LogSink;

/**
 * IKEv2-клиент (общий ключ или логин/пароль, ESP поверх UDP 4500) и интерфейс tun.
 * Ни от каких наших пакетов не зависит. Наружу — только встроенные типы.
 * Колбэки вызываются из внутренних потоков.
 */
public interface Vpn {

    // Local reason codes. Negative: no overlap with 16-bit IKEv2 Notify types (RFC 7296 §3.10).
    /** Down code: disconnect() was called. */
    int DOWN_USER = -1;
    /** Down code: the system revoked our VPN. */
    int DOWN_REVOKED = -2;
    /** Down code: permanent failure. */
    int DOWN_FAILED = -3;
    /** Reconnect code: no usable network, waiting for it. */
    int RECON_NO_NETWORK = -4;
    /** Reconnect code: any other reconnection. */
    int RECON_RETRY = -5;

    static Vpn create(Context ctx) {
        return new VpnImpl(ctx);
    }

    default String dpdState() {
        return "";
    }

    default String extraStats() {
        return "";
    }

    default int pingEvaluated() {
        return 0;
    }

    /**
     * true — идёт звонок: жёсткий watchdog (watchdog рвёт туннель при тишине ESP).
     * false — звонка нет: мягкий watchdog (MOBIKE-refresh, затем реконнект).
     * Вызывается только из App.begin()/App.finish().
     */
    default void setStrict(boolean on) {
    }

    /**
     * Куда писать журнал событий (null — никуда). Строки без секретов.
     */
    default void setLogSink(LogSink s) {
    }

    void setListener(Listener l);

    /**
     * Проверяет согласие пользователя на VPN. true — согласие уже есть.
     * false — показан системный диалог (нужен Activity), результат придёт в onActivityResult
     * с requestCode; после RESULT_OK надо снова вызвать connect().
     */
    boolean consent(Context activity, int requestCode);

    /**
     * Поднимает туннель к host (IKE на UDP 500, дальше NAT-T на 4500). Если туннель уже есть
     * (наш или чужой системный) — он заменяется.
     * <ul>
     * <li>psk не пустой — вход по общему ключу; login — IKE-идентификатор клиента
     *     (с «@» почта, четыре числа через точки — IPv4, иначе FQDN).</li>
     * <li>psk пустой — вход по логину и паролю (EAP-MSCHAPv2). Сервер обязан показать
     *     сертификат с именем host в SAN; ca — PEM своего корневого сертификата
     *     (пусто — системное хранилище доверия).</li>
     * </ul>
     * apps — имена пакетов через пробел или перевод строки: их трафик тоже пойдёт через туннель.
     * Само приложение всегда включено; остальная система идёт напрямую.
     */
    void connect(String host, String login, String password, String psk, String ca, String apps, String healthcheckIp, int pingIntervalSec);

    default void connect(String host, String login, String password, String psk, String ca, String apps, String healthcheckIp) {
        connect(host, login, password, psk, ca, apps, healthcheckIp, 5);
    }

    default void connect(String host, String login, String password, String psk, String ca, String apps) {
        connect(host, login, password, psk, ca, apps, null, 5);
    }

    /**
     * Закрывает туннель и интерфейс. Можно звать в любом состоянии.
     */
    void disconnect();

    /**
     * Restarts the current session from scratch without reporting onDown.
     * No-op if no session is running.
     */
    default void reconnect() {
    }

    default boolean mobike() {
        return false;
    }

    interface Listener {
        /**
         * Туннель поднят; iface — имя tun-интерфейса, например "tun0".
         */
        default void onUp(String iface) {
        }

        /**
         * The tunnel failed to come up or went down. code is one of DOWN_*;
         * text is for display and logs only, never branch on it.
         */
        default void onDown(int code, String text) {
        }

        /**
         * Reconnection is in progress. code is one of RECON_*;
         * attempt is the current attempt number (1, 2, ...).
         */
        default void onReconnecting(int code, int attempt) {
        }

        default void onPingLoss(int lostCount) {
        }

        /**
         * Перегенерация ключей (Child/IKE rekey) или связанное событие; info — краткое описание.
         */
        default void onRekey(String info) {
        }
    }
}
