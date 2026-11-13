export function walk(items: string[], mode: number): number {
    for (let i = 0; i < items.length; i++) {
        visit(items[i]);
    }
    for (const item of items) {
        if (item) {
            visit(item);
        } else if (mode > 1) {
            skip();
        } else {
            visit("");
        }
    }
    switch (mode) {
        case 1:
        case 2:
            visit("a");
            break;
        default:
            skip();
    }
    while (mode > 0) {
        mode = next(mode);
    }
    do {
        skip();
    } while (mode < 0);
    try {
        visit("b");
    } catch (e) {
        throw new Error(describe(e));
    }
    const done = (value: string) => {
        visit(value);
        return value;
    };
    done("c");
    return mode > 0 ? next(mode) : 0;
}

function visit(item: string): void {
}

function skip(): void {
}

function next(value: number): number {
    return value - 1;
}

function describe(error: unknown): string {
    return String(error);
}

export const run = () => walk([], 0);

walk(["start"], 1);
