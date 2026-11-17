import {useCallback, useEffect, useState} from "react";
import {Store} from "./store";

interface ListProps {
    store: Store;
    title: string;
    onDone(count: number): void;
}

export function List({store, title, onDone}: ListProps) {
    const [items, setItems] = useState<string[]>([]);
    const add = useCallback((item: string) => {
        store.save(item);
        refresh();
    }, [store]);
    function refresh() {
        setItems(store.load());
        onDone(items.length);
    }
    useEffect(() => {
        refresh();
    }, []);
    const visible = items.filter(item => item.length > 0);
    const Row = ({text}: {text: string}) => <li onClick={() => add(text)}>{text}</li>;
    return <ul title={title}>
        {visible.map(item => <Row text={item}/>)}
        <Editor onSubmit={add}/>
    </ul>;
}

function Editor(props: {onSubmit: (item: string) => void}) {
    const {onSubmit} = props;
    return <button onClick={() => onSubmit("x")}/>;
}
