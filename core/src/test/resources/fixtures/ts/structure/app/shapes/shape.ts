export interface Shape {
    area(): number;
    name: string;
}

export type Named = Shape & { label: Label };

export enum Label {
    Small,
    Large
}

export abstract class Base implements Shape {
    name = "base";
    private cache = new Map<string, number>();

    constructor(private readonly scale: number) {
    }

    abstract area(): number;

    get size(): number {
        return this.area() * this.scale;
    }

    set size(value: number) {
        this.resize(value);
    }

    resize(value: number): void;
    resize(value: number, exact?: boolean): void {
        if (exact) {
            this.cache.clear();
        }
    }
}
