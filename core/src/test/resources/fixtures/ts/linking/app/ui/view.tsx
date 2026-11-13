import React from "react";
import {Store, Listener, formatValue} from "@acme/core";
import plain from "@acme/core/src/format";
import * as format from "@acme/core/src/format";
import legacy, {Helper} from "@acme/core/src/legacy";
import {Panel} from "./panel";

export class View extends React.Component implements Listener {
    constructor(private store: Store) {
        super({});
        store.add(this);
    }

    changed(key: string): void {
        this.setState({key});
        this.store.set(formatValue(1));
        Helper.help();
    }

    render() {
        return <Panel title={plain(2)}><Label text={legacy("x")}/></Panel>;
    }
}

function Label(props: {text: string}) {
    const store = new Store();
    store.set(format.format(3));
    props.onChange();
    return <span>{props.text}</span>;
}
