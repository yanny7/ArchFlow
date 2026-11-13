import {Base} from "./shape";

export class Circle extends Base {
    static count = Circle.create();

    area(): number {
        return Math.PI;
    }

    onClick = () => {
        this.resize(1);
    };

    static create(): number {
        return 0;
    }
}

export namespace Geometry {
    export function unit(): Circle {
        return new Circle(1);
    }
}
