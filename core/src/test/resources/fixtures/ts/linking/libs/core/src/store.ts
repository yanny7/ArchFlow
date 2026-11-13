export interface Listener {
    changed(key: string): void;
}

export class Store {
    private listeners: Listener[] = [];

    add(listener: Listener): void {
        this.listeners.push(listener);
    }

    set(key: string): void {
        for (const listener of this.listeners) {
            listener.changed(key);
        }
    }
}
