package src.api;

/** Состояние фоновой генерации во временном дереве сервера. */
public record Generation(String id, int completed, boolean ready) {}
