import { Empty } from './states';
import { Screen } from './Screen';

/** Stands in for a screen that a later task builds. It has the title, the h1 and an honest sentence. */
export function Placeholder({ title }: { title: string }) {
  return (
    <Screen title={title}>
      <Empty>This screen is not available yet. Use the links above to go to another screen.</Empty>
    </Screen>
  );
}
