import { ActivityView } from "@/components/plata/activity-view";

export const metadata = {
  title: "Activity",
};

export default function ActivityPage() {
  return (
    <div className="space-y-8">
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-tight">Activity</h1>
        <p className="text-sm text-muted-foreground">Every deposit, withdrawal and transfer.</p>
      </div>

      <ActivityView />
    </div>
  );
}
