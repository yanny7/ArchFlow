import {View} from "./view";

export function Panel(props: {title: string, children?: unknown}) {
    return <div>{props.title}<View store={null}/></div>;
}
