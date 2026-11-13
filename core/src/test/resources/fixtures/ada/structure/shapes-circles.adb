package body Shapes.Circles is
   overriding function Area (C : Circle) return Float is
   begin
      return 3.14 * C.Radius;
   end Area;

   procedure Draw (S : in out Shape'Class; Times : Natural := 1) is
      X : Float := S.Area;
      procedure Inner is
      begin
         Put_Line ("x");
      end Inner;
   begin
      for I in 1 .. Times loop
         if X > 1.0 then
            Inner;
         elsif X < 0.0 then
            raise Constraint_Error with "neg";
         else
            Ada.Text_IO.Put_Line (Float'Image (Area (S)));
         end if;
      end loop;
      while X > 0.0 loop
         X := X - 1.0;
      end loop;
      case Times is
         when 0 | 1 => Int_Lists.Append (1);
         when others => null;
      end case;
      declare
         L : Int_Lists.List;
      begin
         L.Clear;
      end;
      select
         accept Start;
      or
         delay 1.0;
      end select;
   exception
      when E : Constraint_Error =>
         Log (E);
      when others =>
         raise;
   end Draw;

   task body Worker is
   begin
      accept Start (N : Integer) do
         Count := N;
      end Start;
   end Worker;

   protected body Lock is
      procedure Take is
      begin
         Busy := True;
      end Take;
   end Lock;

   procedure Helper is separate;
end Shapes.Circles;
