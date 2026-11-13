separate (Shapes.Circles)
procedure Helper is
   function Twice (X : Integer) return Integer is (X * 2);
   procedure Free is new Ada.Unchecked_Deallocation (Rec, Rec_Access);
   package Short renames Ada.Strings;
   use type Ada.Calendar.Time;
   T : Circle;
begin
   select
      Worker.Start (1);
   or
      delay 2.0;
   end select;
   select
      when Ready =>
         accept Stop;
   or
      terminate;
   end select;
   T.Draw;
   return;
end Helper;
